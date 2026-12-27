package io.github.handsomevictor.weather.data.remote

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.remote.openmeteo.forecastUrl
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class OpenMeteoForecastTest {
    private fun parse(text: String) = parseForecast(testJson, text, Instant.EPOCH)

    @Tag("core")
    @Test
    fun `reads a real answer`() {
        val forecast = parse(fixture("openmeteo/forecast_full.json"))
        assertEquals(ZoneId.of("Europe/Paris"), forecast.zone)
        assertEquals(6.2, forecast.current?.temperature)
        assertEquals(3, forecast.current?.weatherCode)
        assertEquals(false, forecast.current?.isDay)
        assertEquals(48, forecast.quarterHours.size)
        assertEquals(setOf(Duration.ofHours(1)), forecast.hours.zipWithNext { a, b -> Duration.between(a.time, b.time) }.toSet())
        val today = forecast.days.first()
        assertEquals(LocalDate.of(2026, 12, 23), today.date)
        assertEquals("08:42", today.sunrise?.atZone(forecast.zone)?.toLocalTime().toString().take(5))
        assertNull(today.sunIsUpAllDay)
    }

    @Test
    fun `the answer for the app has yesterday and 16 days`() {
        val url = forecastUrl("https://api.open-meteo.com/".toHttpUrl(), GridPoint.of(48.8584, 2.2945), ForecastDetail.Full)
        assertEquals(listOf("16", "1"), listOf("forecast_days", "past_days").map(url::queryParameter))
        val forecast = parse(fixture("openmeteo/forecast_with_yesterday.json"))
        assertEquals(17, forecast.days.size)
        assertEquals(LocalDate.of(2026, 12, 22), forecast.days.first().date)
        assertEquals(17 * 24, forecast.hours.size)
        // The short steps start now, not yesterday.
        assertEquals(48, forecast.quarterHours.size)
        assertTrue(Duration.between(forecast.quarterHours.first().time, forecast.current!!.time) <= Duration.ofMinutes(15))
    }

    @Test
    fun `the answer for a widget has yesterday, whose sun can set after midnight`() {
        val url = forecastUrl("https://api.open-meteo.com/".toHttpUrl(), GridPoint.of(48.8584, 2.2945), ForecastDetail.Widget)
        assertEquals(listOf("7", "1", "24"), listOf("forecast_days", "past_days", "forecast_hours").map(url::queryParameter))
    }

    @Test
    fun `leaves out the sixteenth day, which has only sunrise and sunset`() {
        val days = parse(fixture("openmeteo/forecast_full.json")).days
        assertEquals(15, days.size)
        assertTrue(days.all { it.maxTemperature != null })
    }

    @Test
    fun `reads the small answer for widgets`() {
        val forecast = parse(fixture("openmeteo/forecast_widget.json"))
        assertEquals(12, forecast.hours.size)
        assertTrue(forecast.hours.all { it.temperature != null })
        assertTrue(forecast.hours.dropLast(1).all { it.precipitationProbability != null })
        assertEquals(4, forecast.days.size)
        assertTrue(forecast.quarterHours.isEmpty())
    }

    @Test
    fun `the answer for widgets has everything that they show`() {
        val forecast = parse(fixture("openmeteo/forecast_widget_details.json"))
        val current = forecast.current!!
        assertEquals(9.5, current.apparentTemperature)
        assertEquals(4.6, current.windSpeed)
        assertEquals(87, current.humidity)
        assertEquals(24, forecast.hours.size)
        assertTrue(forecast.hours.all { it.temperature != null && it.weatherCode != null })
        // The amount of an hour is in the answer at its end.
        assertTrue(forecast.hours.dropLast(1).all { it.precipitationProbability != null && it.precipitation != null })
        assertEquals(36, forecast.quarterHours.size)
        assertEquals(7, forecast.days.size)
        assertTrue(forecast.days.all { it.sunrise != null && it.sunset != null && it.uvIndex != null })
    }

    @Test
    fun `polar night and polar day have no sunrise`() {
        val night = parse(fixture("openmeteo/polar_night.json")).days.first()
        assertNull(night.sunrise)
        assertEquals(false, night.sunIsUpAllDay)
        // The archive answer has no temperatures, so add one to keep the day.
        val day = parse(fixture("openmeteo/polar_day.json").replace("\"daily\":{", "\"daily\":{\"temperature_2m_max\":[5,5],")).days.first()
        assertNull(day.sunset)
        assertEquals(true, day.sunIsUpAllDay)
    }

    @Test
    fun `an empty answer and missing lists give an empty forecast`() {
        val empty = parse("{}")
        assertNull(empty.current)
        assertTrue(empty.hours.isEmpty() && empty.days.isEmpty() && empty.quarterHours.isEmpty())
        assertTrue(parse("""{"hourly":{"time":[0,3600]},"daily":{"time":[0]}}""").hours.isEmpty())
    }

    @Test
    fun `precipitation belongs to the time before in the answer and to the time after in the app`() {
        val forecast = parse(
            """{"hourly":{"time":[0,3600],"temperature_2m":[1,2],"precipitation":[9,3],"precipitation_probability":[90,30]},
              "minutely_15":{"time":[900,1800],"precipitation":[0,1]}}""",
        )
        assertEquals(3.0, forecast.hours.first().precipitation)
        assertEquals(30, forecast.hours.first().precipitationProbability)
        assertEquals(1.0, forecast.quarterHours.first { it.time == Instant.ofEpochSecond(900) }.precipitation)
    }

    @Test
    fun `lists that are too short leave the rest empty`() {
        val hours = parse("""{"hourly":{"time":[0,3600,7200],"temperature_2m":[1,2,3],"precipitation":[0,0.5]}}""").hours
        assertEquals(listOf(0.5, null, null), hours.map { it.precipitation })
    }

    @Test
    fun `impossible values become empty`() {
        val forecast = parse(
            """{"timezone":"Nowhere/Land","utc_offset_seconds":3600,
              "current":{"time":0,"temperature_2m":999,"relative_humidity_2m":-5,"weather_code":3},
              "hourly":{"time":[0,3600],"temperature_2m":[20,-300],"precipitation_probability":[50,130]},
              "daily":{"time":[-3600],"temperature_2m_max":[21]}}""",
        )
        assertNull(forecast.current?.temperature)
        assertNull(forecast.current?.humidity)
        assertEquals(3, forecast.current?.weatherCode)
        assertEquals(1, forecast.hours.size)
        assertNull(forecast.hours.single().precipitationProbability)
        assertEquals(LocalDate.of(1970, 1, 1), forecast.days.single().date)
        assertNotNull(forecast.zone)
    }

    @Test
    fun `only two decimals of a position are sent`() {
        for (detail in ForecastDetail.entries) {
            val url = forecastUrl("https://api.open-meteo.com/".toHttpUrl(), GridPoint.of(48.858370, 2.294481), detail)
            assertEquals("48.86", url.queryParameter("latitude"))
            assertEquals("2.29", url.queryParameter("longitude"))
        }
    }
}
