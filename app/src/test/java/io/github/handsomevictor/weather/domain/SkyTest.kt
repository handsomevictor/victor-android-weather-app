package io.github.handsomevictor.weather.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class SkyTest {
    private val sunrise = Instant.parse("2026-06-21T03:47:00Z")
    private val sunset = Instant.parse("2026-06-21T19:58:00Z")
    private val noon = Instant.parse("2026-06-21T12:00:00Z")
    private val today = DayForecast(LocalDate.of(2026, 6, 21), null, null, null, null, sunrise = sunrise, sunset = sunset)

    private fun sky(condition: WeatherCondition?, now: Instant = noon, falls: Falls = Falls.Nothing) = Sky.of(condition, now, today, isDay = true, falls)
    private fun minutes(count: Long) = Duration.ofMinutes(count)

    @Test
    fun `more rain and more snow in the forecast are more in the sky`() {
        val rains = listOf(WeatherCondition.Overcast, WeatherCondition.Drizzle, WeatherCondition.LightRain, WeatherCondition.Rain, WeatherCondition.HeavyRain)
            .map { sky(it) }
        assertEquals(rains.map { it.rain }.distinct().sorted(), rains.map { it.rain })
        assertEquals(rains.map { it.gloom }.distinct().sorted(), rains.map { it.gloom })
        assertTrue(rains.all { it.snow == 0f })
        val snows = listOf(WeatherCondition.Overcast, WeatherCondition.LightSnow, WeatherCondition.Snow, WeatherCondition.HeavySnow).map { sky(it) }
        assertEquals(snows.map { it.snow }.distinct().sorted(), snows.map { it.snow })
        assertTrue(snows.all { it.rain == 0f })
    }

    @Test
    fun `only what is named or measured falls`() {
        for (condition in WeatherCondition.entries) {
            val sky = sky(condition)
            assertEquals("$condition", condition.isWet, sky.rain > 0 || sky.snow > 0)
            assertEquals("$condition", condition.isSnow, sky.snow > 0 && sky.rain == 0f)
            assertEquals("$condition", condition == WeatherCondition.Thunderstorm || condition == WeatherCondition.ThunderstormWithHail, sky.thunder > 0)
        }
        assertEquals(0f, sky(null).rain)
    }

    @Test
    fun `it rains when the sentence says so, although the name is another one`() {
        assertTrue(sky(WeatherCondition.Overcast, falls = Falls.Rain).rain > 0)
        assertTrue(sky(WeatherCondition.Overcast, falls = Falls.Snow).snow > 0)
        // The name knows better how much it is.
        assertEquals(sky(WeatherCondition.HeavyRain), sky(WeatherCondition.HeavyRain, falls = Falls.Rain))
    }

    @Test
    fun `day, night and the time between them`() {
        fun light(now: Instant) = sky(WeatherCondition.Clear, now).run { daylight to twilight }
        assertEquals(1f to 0f, light(noon))
        assertEquals(0f to 0f, light(sunset + minutes(120)))
        assertEquals(0f to 0f, light(sunrise - minutes(120)))
        assertEquals(0.5f to 1f, light(sunset))
        assertEquals(0.5f to 1f, light(sunrise))
        val evening = (-60L..60L step 10).map { light(sunset + minutes(it)).first }
        assertEquals(evening.sortedDescending(), evening)
    }

    @Test
    fun `without the times of the sun`() {
        fun daylight(day: DayForecast?, isDay: Boolean) = Sky.of(WeatherCondition.Clear, noon, day, isDay).daylight
        val unknown = today.copy(sunrise = null, sunset = null)
        assertEquals(1f, daylight(unknown, isDay = true))
        assertEquals(0f, daylight(unknown, isDay = false))
        assertEquals(0f, daylight(null, isDay = false))
        // Polar day and polar night.
        assertEquals(1f, daylight(unknown.copy(sunIsUpAllDay = true), isDay = false))
        assertEquals(0f, daylight(unknown.copy(sunIsUpAllDay = false), isDay = true))
    }

    @Test
    fun `the wind blows the rain to the side where it goes`() {
        fun wind(speed: Double?, direction: Int?) = Sky.of(WeatherCondition.Rain, noon, today, true, windSpeed = speed, windDirection = direction).wind
        assertTrue("from the west", wind(40.0, 270) > 0.4f)
        assertTrue("from the east", wind(40.0, 90) < -0.4f)
        assertEquals(0f, wind(40.0, 0), 0.01f)
        assertEquals(1f, wind(300.0, 270))
        assertEquals(0f, wind(null, 270))
        assertEquals(0f, wind(40.0, null))
    }

    @Test
    fun `one sky turns into another one`() {
        val dry = sky(WeatherCondition.Clear)
        val wet = sky(WeatherCondition.HeavyRain)
        assertEquals(dry, dry.towards(wet, 0f))
        assertEquals(wet, dry.towards(wet, 1f))
        assertEquals(0.5f, dry.towards(wet, 0.5f).rain)
    }

    @Test
    fun `no stars and no sun appear on the way from no weather to a dark sky full of clouds`() {
        val night = Sky(daylight = 0f, clouds = 0.95f, rain = 0.6f)
        assertEquals(night, Sky.Unknown.towards(night, 1f))
        for (part in listOf(0f, 0.2f, 0.5f, 0.9f)) {
            val between = Sky.Unknown.towards(night, part)
            assertEquals(night.daylight, between.daylight)
            assertEquals(night.clouds, between.clouds)
            assertEquals(1 - part, between.unknown, 0.001f)
            assertEquals(0.6f * part, between.rain, 0.001f)
        }
    }
}
