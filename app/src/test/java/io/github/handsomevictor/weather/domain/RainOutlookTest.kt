package io.github.handsomevictor.weather.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class RainOutlookTest {
    private val start = Instant.parse("2026-12-23T12:00:00Z")
    private val now = start + Duration.ofMinutes(5)
    private fun at(minutes: Long) = start + Duration.ofMinutes(minutes)

    /** Twelve hours in steps of 15 minutes. Rain in the given ranges of minutes. */
    private fun forecast(vararg rain: IntRange, probability: Int = 0, amount: Double = 0.5) = Forecast(
        zone = ZoneOffset.UTC, fetchedAt = start, current = null, days = emptyList(),
        hours = List(24) { HourForecast(at(it * 60L), 10.0, probability) },
        quarterHours = List(48) { i -> QuarterHourForecast(at(i * 15L), if (rain.any { i * 15 in it }) amount else 0.0) },
    )

    @Test
    fun `it rains now and stops later`() =
        assertEquals(RainOutlook.Raining(at(45)), rainOutlook(now, forecast(0..<45)))

    @Test
    fun `a shower now and another one later`() {
        assertEquals(RainOutlook.Raining(at(15), again = at(120)), rainOutlook(now, forecast(0..<15, 120..<150)))
        assertEquals(RainOutlook.Raining(at(15)), rainOutlook(now, forecast(0..<15, 600..<650)), "after the window")
    }

    /** "Raining until about 16:00", and the bars below it showed 100% from 16:00 to 18:00 and 80% after that. */
    @Test
    fun `the rain does not end while the chart below is sure of it`() {
        fun withChances(rain: IntRange, vararg chances: Pair<Long, Int>) = forecast(rain).run {
            copy(hours = hours.map { hour -> hour.copy(precipitationProbability = chances.toMap().entries.firstOrNull { at(it.key * 60) == hour.time }?.value ?: 0) })
        }
        assertEquals(RainOutlook.Raining(at(420)), rainOutlook(now, withChances(0..<240, 3L to 100, 4L to 100, 5L to 100, 6L to 80, 7L to 30)))
        assertEquals(RainOutlook.Starts(at(60), Duration.ofHours(2)), rainOutlook(now, withChances(60..<120, 1L to 100, 2L to 90)))
        assertEquals(RainOutlook.Raining(at(240)), rainOutlook(now, withChances(0..<240, 3L to 100, 4L to 70, 5L to 100)), "not certain")
        assertEquals(RainOutlook.Raining(at(195)), rainOutlook(now, withChances(0..<195, 3L to 100)), "the hour in which it ends")
        assertEquals(RainOutlook.Raining(at(300)), rainOutlook(now, withChances(0..<195, 3L to 100, 4L to 100)), "and the one after it")
    }

    @Test
    fun `a shower that comes before the likely end of another one is the same rain`() {
        val showers = forecast(0..<60, 180..<240)
        val sure = showers.copy(hours = showers.hours.map { it.copy(precipitationProbability = if (it.time in at(60)..at(120)) 100 else 0) })
        assertEquals(RainOutlook.Raining(at(60), again = at(180)), rainOutlook(now, showers))
        assertEquals(RainOutlook.Raining(at(240)), rainOutlook(now, sure))
    }

    @Test
    fun `it rains now and the end is not in sight`() =
        assertEquals(RainOutlook.Raining(null, lasting = true), rainOutlook(now, forecast(0..<720)))

    @Test
    fun `it will rain`() =
        assertEquals(RainOutlook.Starts(at(120), Duration.ofHours(3)), rainOutlook(now, forecast(120..<300)))

    @Test
    fun `a dry break of 30 minutes belongs to the same rain`() =
        assertEquals(RainOutlook.Starts(at(60), Duration.ofMinutes(90)), rainOutlook(now, forecast(60..<90, 120..<150)))

    @Test
    fun `showers with longer breaks`() =
        assertEquals(RainOutlook.OnAndOff(at(60), at(330)), rainOutlook(now, forecast(60..<90, 180..<210, 300..<330)))

    @Test
    fun `no rain within eight hours`() {
        assertEquals(RainOutlook.Dry, rainOutlook(now, forecast()))
        assertEquals(RainOutlook.Dry, rainOutlook(now, forecast(600..<700)))
        assertEquals(RainOutlook.Dry, rainOutlook(now, forecast(0..<720, amount = 0.05)))
    }

    @Test
    fun `a high probability without an amount is not called dry`() =
        assertEquals(RainOutlook.Possible(60), rainOutlook(now, forecast(probability = 60)))

    /** "Light rain" at the top of the page, and "No rain in the next 8 hours" below it. */
    @Test
    fun `rain that the page names is not denied, however little it is`() {
        val drizzle = forecast(0..<720, amount = 0.05)
        assertEquals(RainOutlook.AlmostDry, rainOutlook(now, drizzle, conditionNow = WeatherCondition.LightRain))
        assertEquals(RainOutlook.AlmostDry, rainOutlook(now, forecast(), conditionNow = WeatherCondition.Drizzle))
        assertEquals(RainOutlook.Dry, rainOutlook(now, drizzle, conditionNow = WeatherCondition.Overcast))
        assertEquals(RainOutlook.Possible(60), rainOutlook(now, forecast(probability = 60), conditionNow = WeatherCondition.LightRain))
        assertEquals(
            RainOutlook.Starts(at(120), Duration.ofHours(3)),
            rainOutlook(now, forecast(120..<300), conditionNow = WeatherCondition.LightRain),
        )
    }

    /** "Rain from 07:45, for about 15 minutes" above a chart with 0 % at every hour. */
    @Test
    fun `a single drop is not announced`() {
        assertEquals(RainOutlook.Dry, rainOutlook(now, forecast(120..<135, amount = 0.1)))
        assertEquals(RainOutlook.Dry, rainOutlook(now, forecast(0..<15, amount = 0.1)))
        assertEquals(RainOutlook.Starts(at(120), Duration.ofMinutes(15)), rainOutlook(now, forecast(120..<135, amount = 0.2)))
        assertEquals(RainOutlook.Starts(at(120), Duration.ofMinutes(30)), rainOutlook(now, forecast(120..<150, amount = 0.1)))
        assertEquals(RainOutlook.Raining(at(30)), rainOutlook(now, forecast(0..<30, amount = 0.1)))
    }

    @Test
    fun `everything that falls is wet`() {
        val dry = setOf(
            WeatherCondition.Clear, WeatherCondition.MostlyClear, WeatherCondition.PartlyCloudy, WeatherCondition.Overcast, WeatherCondition.Fog,
        )
        assertEquals(dry, WeatherCondition.entries.filterNot { it.isWet }.toSet())
    }

    /** At any minute of the hour. The ninth hour begins within eight hours, but the chart does not show it any more. */
    @Test
    fun `the probability is the highest one of the eight hours of the chart`() {
        val rising = forecast().copy(hours = List(24) { HourForecast(at(it * 60L), 10.0, 40 + it) })
        for (minute in 0L..59) {
            val inChart = rising.chartHours(at(minute), null).maxOf { it.probability!! }
            assertEquals(RainOutlook.Possible(inChart), rainOutlook(at(minute), rising), "$minute minutes past the hour")
        }
    }

    @Test
    fun `a station that measures rain wins over a dry forecast`() {
        assertEquals(RainOutlook.Raining(null), rainOutlook(now, forecast(), rainMeasured = true))
        assertEquals(RainOutlook.Raining(at(45)), rainOutlook(now, forecast(15..<45), rainMeasured = true))
    }

    @Test
    fun `whole hours are used where 15 minute steps are missing`() {
        val hourly = forecast().copy(
            quarterHours = emptyList(),
            hours = List(24) { HourForecast(at(it * 60L), 10.0, 0, precipitation = if (it in 4..5) 1.0 else 0.0) },
        )
        assertEquals(RainOutlook.Starts(at(240), Duration.ofHours(2)), rainOutlook(now, hourly))
    }

    @Test
    fun `without data nothing is claimed`() =
        assertEquals(RainOutlook.Unknown, rainOutlook(now, forecast().copy(quarterHours = emptyList(), hours = emptyList())))

    /** The code for light rain in five of the next hours, with 0.00 mm and 0%, and "no rain for 8 hours" above them. */
    @Test
    fun `the weather of an hour is only wet when the sentence says so too`() {
        fun condition(code: Int?, amount: Double?, probability: Int?) = HourForecast(now, 10.0, probability, amount, code).noticeableCondition
        assertEquals(WeatherCondition.Overcast, condition(61, 0.0, 0))
        assertEquals(WeatherCondition.Overcast, condition(71, 0.1, null))
        assertEquals(WeatherCondition.LightRain, condition(61, 0.2, 0))
        assertEquals(WeatherCondition.LightRain, condition(61, 0.0, 40), "the sentence says that rain is possible")
        assertEquals(WeatherCondition.LightRain, condition(61, null, 0), "nobody knows how much")
        // These are dangerous, also when it is only a little.
        assertEquals(WeatherCondition.FreezingRain, condition(56, 0.0, 0))
        assertEquals(WeatherCondition.Thunderstorm, condition(95, 0.0, 0))
        assertEquals(WeatherCondition.Clear, condition(0, 0.0, 0))
        assertEquals(null, condition(null, 0.0, 0))
    }
}
