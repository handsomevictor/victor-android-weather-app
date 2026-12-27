package io.github.handsomevictor.weather.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WeatherNowTest {
    private val start = Instant.parse("2026-12-23T12:00:00Z")
    private fun at(minutes: Long) = start + Duration.ofMinutes(minutes)

    /** Every hour is one degree warmer, from 10 degrees on. */
    private fun forecast(first: Instant = start, probabilities: List<Int> = List(24) { it }) = Forecast(
        zone = ZoneId.of("Asia/Tokyo"), fetchedAt = start, current = null, quarterHours = emptyList(),
        hours = probabilities.mapIndexed { i, p -> HourForecast(first + Duration.ofHours(i.toLong()), 10.0 + i, p) },
        days = List(5) { DayForecast(LocalDate.of(2026, 12, 23).plusDays(it.toLong()), 0, 8.0, 2.0, 10) },
    )

    @Test
    fun `the age of the data`() {
        fun age(minutes: Long) = DataAge.of(start, at(minutes))
        assertEquals(listOf(DataAge.Fresh, DataAge.Fresh, DataAge.Stale, DataAge.Stale, DataAge.Expired), listOf(-5L, 179, 180, 719, 720).map(::age))
    }

    @Test
    fun `an old current value gives way to the forecast for now`() {
        val current = CurrentConditions(start, 5.0)
        assertEquals(5.0, forecast().temperatureAt(at(90), current))
        assertEquals(11.75, forecast().temperatureAt(at(105), current)!!, 1e-9)
        assertEquals(12.0, forecast().temperatureAt(at(120), null)!!, 1e-9)
        assertNull(forecast().temperatureAt(at(30 * 60), current))
        assertNull(forecast().temperatureAt(at(-30), null))
    }

    @Test
    fun `the chart starts with this hour and with the temperature of now`() {
        // The clock of a phone is never at a full millisecond.
        val hours = forecast().chartHours(at(125).plusNanos(123_456_789), temperatureNow = 5.0)
        assertEquals(at(120), hours.first().time)
        assertEquals(listOf(5.0, 13.0, 14.0), hours.take(3).map { it.temperature })
        assertEquals(8, hours.size)
        assertEquals(3, forecast().chartHours(at(21 * 60 + 1), null).size)
        assertTrue(forecast().chartHours(at(40 * 60), null).isEmpty())
        // The clock of the phone is behind the one of the source.
        assertEquals(at(-60), forecast().chartHours(at(-1), 5.0).first().time)
    }

    @Test
    fun `hours that start at half past, as in India`() {
        val hours = forecast(first = at(30)).chartHours(at(95), null)
        assertEquals(at(90), hours.first().time)
        assertEquals(11.0, hours.first().temperature)
    }

    @Test
    fun `rain is near when it is likely within two hours`() {
        fun near(vararg probabilities: Int) = forecast(probabilities = probabilities.toList()).rainIsNear(at(10))
        assertTrue(near(50, 0, 0, 0))
        assertTrue(near(0, 0, 50, 0))
        assertFalse(near(49, 49, 49, 90))
    }

    /** In the north of Alaska, the sun of a day in June sets after midnight. */
    @Test
    fun `the sun can still be up after midnight`() {
        val zone = ZoneId.of("America/Nome")
        fun local(day: Int, hour: Int, minute: Int) = LocalDate.of(2026, 6, day).atTime(hour, minute).atZone(zone).toInstant()
        fun day(day: Int) = DayForecast(LocalDate.of(2026, 6, day), 0, 8.0, 2.0, 10, sunrise = local(day, 4, 20), sunset = local(day + 1, 0, 47))
        val forecast = forecast().copy(zone = zone, days = listOf(day(20), day(21)))
        assertEquals(listOf(true, true, false, false, true), listOf(local(20, 23, 59), local(21, 0, 46), local(21, 0, 47), local(21, 4, 19), local(21, 4, 20)).map { forecast.sunIsUpAt(it) })
        assertNull(forecast.sunIsUpAt(local(25, 12, 0)))
        val lights = (0L..90L step 10).map { forecast.skyAt(local(21, 0, 0) + Duration.ofMinutes(it), null, false).daylight }
        assertEquals(1f, lights.first())
        assertEquals(0f, lights.last())
        assertTrue(lights.zipWithNext().all { (before, after) -> before - after in 0f..0.2f }, "$lights")
    }

    @Test
    fun `the next days follow the calendar of the place`() {
        // In Tokyo it is already the 24th.
        assertEquals(listOf(25, 26, 27), forecast().nextDays(at(4 * 60), 3).map { it.date.dayOfMonth })
        assertEquals(listOf(24, 25, 26), forecast().nextDays(at(0), 3).map { it.date.dayOfMonth })
    }

    @Test
    fun `compares with the same time yesterday`() {
        // One degree more in every hour.
        assertEquals(24.0, forecast(probabilities = List(48) { 0 }).changeSinceYesterday(at(24 * 60 + 90))!!, 1e-9)
        assertNull(forecast(probabilities = List(48) { 0 }).changeSinceYesterday(at(23 * 60)))
        assertNull(forecast().changeSinceYesterday(at(24 * 60 + 90)))
    }

    @Test
    fun `the days from today on, where the place is`() {
        assertEquals(23, forecast().daysFromToday(at(0)).first().date.dayOfMonth)
        assertEquals(24, forecast().daysFromToday(at(4 * 60)).first().date.dayOfMonth)
        assertTrue(forecast().daysFromToday(at(10 * 24 * 60)).isEmpty())
    }

    @Test
    fun `the hour of a moment`() {
        assertEquals(at(60), forecast().hourAt(at(119))?.time)
        assertNull(forecast().hourAt(at(-1)))
        assertNull(forecast().hourAt(at(24 * 60)))
    }
}
