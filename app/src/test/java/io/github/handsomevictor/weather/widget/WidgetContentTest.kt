package io.github.handsomevictor.weather.widget

import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentConditions
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.HourForecast
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.work.nextRedraw
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class WidgetContentTest {
    private val midnight = Instant.parse("2026-12-23T00:00:00Z")
    private fun at(hour: Int, minute: Int = 0) = midnight + Duration.ofMinutes(hour * 60L + minute)

    private fun content(fetchedAt: Instant, now: Instant, probability: Int = 0, zone: ZoneId = ZoneOffset.UTC) = WidgetContent.of(
        PlaceWeather(
            Forecast(
                fetchedAt = fetchedAt, zone = ZoneOffset.UTC, current = null,
                hours = List(48) { HourForecast(at(it), temperature = it.toDouble(), precipitationProbability = probability) },
                quarterHours = emptyList(), days = emptyList(),
            ),
            current = null,
        ),
        tried = true, now, zone,
    )

    @Test
    fun `data is normal, then grey, then gone`() {
        fun state(age: Duration) = content(at(1), at(1) + age).state
        assertEquals(WidgetState.Fresh, state(Duration.ofMinutes(179)))
        assertEquals(WidgetState.Stale, state(Duration.ofHours(3)))
        assertEquals(WidgetState.Stale, state(Duration.ofMinutes(719)))
        assertEquals(WidgetState.Expired, state(Duration.ofHours(12)))
        val expired = content(at(1), at(14))
        assertNull(expired.temperature)
        assertTrue(expired.hours.isEmpty())
    }

    @Test
    fun `without data it is loading until the first refresh has ended`() {
        assertEquals(WidgetState.Loading, WidgetContent.of(null, tried = false, at(1), ZoneOffset.UTC).state)
        assertEquals(WidgetState.Expired, WidgetContent.of(null, tried = true, at(1), ZoneOffset.UTC).state)
        // Weather of yesterday helps nobody. The same as none.
        assertEquals(WidgetState.Expired, content(at(1), at(14)).state)
    }

    @Test
    fun `it changes with the next hour or with its age, whatever comes first`() {
        assertEquals(at(11), content(at(10), at(10, 30)).changesAt)
        assertEquals(at(13, 20), content(at(10, 20), at(13, 10)).changesAt)
        assertEquals(at(14), content(at(10, 20), at(13, 25)).changesAt)
        assertEquals(at(22, 20), content(at(10, 20), at(22, 10)).changesAt)
        assertNull(content(at(1), at(14)).changesAt)
    }

    private val paris = ZoneId.of("Europe/Paris")
    private fun weather(conditions: CurrentConditions?, hours: List<HourForecast>) = PlaceWeather(
        Forecast(
            zone = paris, fetchedAt = at(12), current = conditions, hours = hours, quarterHours = emptyList(),
            // 8:42 and 16:57 in Paris.
            days = List(3) { DayForecast(LocalDate.of(2026, 12, 23 + it), 3, 8.0, 2.0, 40, sunrise = at(7 + 24 * it, 42), sunset = at(15 + 24 * it, 57), uvIndex = 1.0) },
        ),
        current = conditions?.let { CurrentWeather(it, null) },
    )

    @Test
    fun `every hour has its weather, by day or by night`() {
        val now = CurrentConditions(at(12, 45), 6.4, apparentTemperature = 3.0, weatherCode = 61, isDay = true, windSpeed = 14.0, humidity = 82)
        val hours = List(30) { HourForecast(at(it), 5.0, 60, 1.0, weatherCode = if (it < 15) 3 else 0) }
        val content = WidgetContent.of(weather(now, hours), tried = true, at(12, 50), paris)
        // The first hour is the weather of now, as in the large numbers beside it.
        assertEquals(listOf(WeatherCondition.LightRain, WeatherCondition.Overcast, WeatherCondition.Overcast, WeatherCondition.Clear), content.hours.take(4).map { it.condition })
        assertEquals(WeatherCondition.LightRain, content.condition)
        assertEquals(6.4, content.hours.first().hour.temperature)
        assertEquals(listOf(true, true, true, true, false), content.hours.take(5).map { it.isDay })
        assertEquals(12, content.hours.size)
        assertEquals(listOf(3.0, 14.0), listOf(content.feelsLike, content.windSpeed))
        assertEquals(82, content.humidity)
        assertEquals(LocalDate.of(2026, 12, 23), content.today?.date)
        assertEquals(LocalDate.of(2026, 12, 24), content.days.first().date)
        assertTrue(content.sky!!.rain > 0)
    }

    /** Without the position of the phone, the widgets show the first saved place. That can be anywhere. */
    @Test
    fun `day and night, high and low are those of the place, the hours those of the clock of the phone`() {
        val now = CurrentConditions(at(12, 45), 6.4, weatherCode = 0, isDay = true)
        val phone = ZoneId.of("Pacific/Auckland")
        val content = WidgetContent.of(weather(now, List(48) { HourForecast(at(it), 5.0, 0, 0.0, weatherCode = 0) }), tried = true, at(12, 50), phone)
        assertTrue(content.isDay)
        assertEquals(listOf(true, true, true, true, false), content.hours.take(5).map { it.isDay })
        assertEquals(1f, content.sky!!.daylight)
        assertEquals(LocalDate.of(2026, 12, 23), content.today?.date)
        // It is already the 24th where the phone is. But no day of the place may be left out.
        assertEquals(phone, content.zone)
        assertEquals(LocalDate.of(2026, 12, 24), content.days.first().date)
    }

    /** Paris and Madrid have the same time, London has another one. */
    @Test
    fun `it knows whether the clocks at the place show the time of the phone`() {
        fun isElsewhere(phone: String) = WidgetContent.of(weather(null, List(48) { HourForecast(at(it), 5.0, 0) }), tried = true, at(12, 50), ZoneId.of(phone)).isElsewhere
        assertEquals(listOf(false, false, true, true), listOf("Europe/Paris", "Europe/Madrid", "Europe/London", "Asia/Tokyo").map(::isElsewhere))
    }

    @Test
    fun `a few drops that nobody notices are only clouds`() {
        val dry = WidgetContent.of(weather(null, List(30) { HourForecast(at(it), 5.0, 0, 0.0, weatherCode = 61) }), tried = true, at(12, 50), paris)
        assertEquals(RainOutlook.AlmostDry, dry.rain)
        assertEquals(List(11) { WeatherCondition.Overcast }, dry.hours.drop(1).map { it.condition })
    }

    @Test
    fun `the name of the place is only there when somebody knows it`() {
        val hours = List(48) { HourForecast(at(it), 5.0, 0, 0.0, weatherCode = 0) }
        fun place(name: String?) = WidgetContent.of(weather(null, hours), tried = true, at(14), paris, name).place
        assertEquals("Paris", place("Paris"))
        for (unknown in listOf(null, "", " ")) assertNull(place(unknown))
    }

    @Test
    fun `old data says nothing about the sky of now`() {
        val hours = List(48) { HourForecast(at(it), 5.0, 0, 0.0, weatherCode = 0) }
        assertNotNull(WidgetContent.of(weather(null, hours), tried = true, at(14), paris).sky)
        val stale = WidgetContent.of(weather(null, hours), tried = true, at(16), paris)
        assertEquals(WidgetState.Stale, stale.state)
        assertNull(stale.sky)
    }

    @Test
    fun `it knows that rain is near`() {
        assertTrue(content(at(10), at(10, 5), probability = 50).rainIsNear)
        assertEquals(false, content(at(10), at(10, 5), probability = 49).rainIsNear)
    }

    @Test
    fun `the next drawing is a little after the change, or at midnight when the app writes the date`() {
        assertEquals(at(11, 5), nextRedraw(at(10, 30), changesAt = at(11), midnightIn = null))
        assertEquals(at(22), nextRedraw(at(21, 55), changesAt = at(22), midnightIn = ZoneId.of("UTC+2")))
        assertEquals(at(22), nextRedraw(at(10), changesAt = null, midnightIn = ZoneId.of("UTC+2")))
        assertNull(nextRedraw(at(10), changesAt = null, midnightIn = null))
    }
}
