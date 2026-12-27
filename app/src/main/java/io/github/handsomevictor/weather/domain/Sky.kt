package io.github.handsomevictor.weather.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * What the sky over a place looks like now. Numbers from 0 to 1, so that one sky can slowly turn into another one.
 *
 * @property daylight 0 in the night, 1 in the day.
 * @property twilight 1 when the sun rises or sets.
 * @property clouds how much of the sky they cover.
 * @property gloom how dark they are.
 * @property wind from -1 (a storm to the left) to 1 (a storm to the right), as seen by somebody who looks to the north.
 * @property unknown 1 as long as nobody knows the weather. Then the sky says nothing about it, also not whether it is day.
 */
data class Sky(
    val daylight: Float,
    val twilight: Float = 0f,
    val clouds: Float = 0f,
    val gloom: Float = 0f,
    val rain: Float = 0f,
    val snow: Float = 0f,
    val fog: Float = 0f,
    val thunder: Float = 0f,
    val wind: Float = 0f,
    val unknown: Float = 0f,
) {
    /** The sky on the way from this one to [other]. */
    fun towards(other: Sky, part: Float): Sky {
        fun between(from: Float, to: Float) = from + (to - from) * part
        // Without this, stars and sunlight would shine through for a moment on the way to a dark sky full of clouds.
        val from = if (unknown < 1f) this else other.copy(rain = 0f, snow = 0f, fog = 0f, thunder = 0f, unknown = 1f)
        return Sky(
            between(from.daylight, other.daylight), between(from.twilight, other.twilight), between(from.clouds, other.clouds), between(from.gloom, other.gloom),
            between(from.rain, other.rain), between(from.snow, other.snow), between(from.fog, other.fog), between(from.thunder, other.thunder),
            between(from.wind, other.wind), between(from.unknown, other.unknown),
        )
    }

    companion object {
        val Unknown = Sky(daylight = 0.5f, unknown = 1f)

        /**
         * @param falls rain is measured or expected right now, also when the [condition] does not name it. The sentence about rain says so too.
         * @param isDay counts when the times of the sun are not known.
         * @param yesterday close to the polar circle, its sunset can be after midnight.
         * @param windDirection where the wind comes from, in degrees.
         */
        fun of(
            condition: WeatherCondition?,
            now: Instant,
            today: DayForecast?,
            isDay: Boolean,
            falls: Falls = Falls.Nothing,
            windSpeed: Double? = null,
            windDirection: Int? = null,
            yesterday: DayForecast? = null,
        ): Sky {
            val sun = sun(now, today, yesterday, isDay)
            val named = look(condition)
            val withFall = when {
                condition?.isWet == true || falls == Falls.Nothing -> named
                falls == Falls.Snow -> look(WeatherCondition.LightSnow)
                else -> look(WeatherCondition.Drizzle)
            }
            val push = if (windSpeed == null || windDirection == null) 0.0 else -sin(windDirection * PI / 180) * windSpeed / STORM_KMH
            return withFall.copy(daylight = sun.first, twilight = sun.second, wind = push.toFloat().coerceIn(-1f, 1f))
        }

        private fun look(condition: WeatherCondition?): Sky = when (condition) {
            WeatherCondition.Clear -> Sky(1f)
            WeatherCondition.MostlyClear -> Sky(1f, clouds = 0.25f)
            WeatherCondition.PartlyCloudy, null -> Sky(1f, clouds = 0.5f)
            WeatherCondition.Overcast -> Sky(1f, clouds = 0.95f, gloom = 0.15f)
            WeatherCondition.Fog -> Sky(1f, clouds = 0.7f, gloom = 0.1f, fog = 1f)
            WeatherCondition.Drizzle -> Sky(1f, clouds = 0.9f, gloom = 0.35f, rain = 0.15f)
            WeatherCondition.LightRain -> Sky(1f, clouds = 0.95f, gloom = 0.45f, rain = 0.35f)
            WeatherCondition.FreezingRain -> Sky(1f, clouds = 0.95f, gloom = 0.45f, rain = 0.4f, snow = 0.1f)
            WeatherCondition.Rain -> Sky(1f, clouds = 1f, gloom = 0.65f, rain = 0.65f)
            WeatherCondition.HeavyRain -> Sky(1f, clouds = 1f, gloom = 0.85f, rain = 1f)
            WeatherCondition.LightSnow -> Sky(1f, clouds = 0.9f, gloom = 0.1f, snow = 0.3f)
            WeatherCondition.Snow -> Sky(1f, clouds = 0.95f, gloom = 0.2f, snow = 0.6f)
            WeatherCondition.HeavySnow -> Sky(1f, clouds = 1f, gloom = 0.3f, snow = 1f)
            WeatherCondition.Thunderstorm -> Sky(1f, clouds = 1f, gloom = 1f, rain = 0.8f, thunder = 1f)
            WeatherCondition.ThunderstormWithHail -> Sky(1f, clouds = 1f, gloom = 1f, rain = 1f, snow = 0.1f, thunder = 1f)
        }

        /** How much daylight there is, and how close the sun is to the horizon. */
        private fun sun(now: Instant, today: DayForecast?, yesterday: DayForecast?, isDay: Boolean): Pair<Float, Float> {
            // Minutes since the sun came up, or until it goes down. Negative in the night.
            fun DayForecast.up(): Long? {
                if (sunrise == null || sunset == null) return null
                return minOf(Duration.between(sunrise, now).toMinutes(), Duration.between(now, sunset).toMinutes())
            }
            val ofToday = today?.up() ?: return (if (today?.sunIsUpAllDay ?: isDay) 1f else 0f) to 0f
            val up = maxOf(ofToday, yesterday?.up() ?: ofToday).toFloat()
            val daylight = ((up + TWILIGHT_MINUTES) / (2 * TWILIGHT_MINUTES)).coerceIn(0f, 1f)
            return daylight to (1 - abs(up) / (1.6f * TWILIGHT_MINUTES)).coerceIn(0f, 1f)
        }

        private const val TWILIGHT_MINUTES = 30f

        /** With this wind the rain falls as slanted as it gets. */
        private const val STORM_KMH = 70.0
    }
}

/**
 * The sky over the place of this forecast. Like the sentence about rain: when that says "it rains now", rain falls, also when the name of the
 * weather is "overcast".
 *
 * @param current null when it is too old.
 */
fun Forecast.skyAt(now: Instant, current: CurrentConditions?, rainMeasured: Boolean, zone: ZoneId = this.zone): Sky {
    val named = WeatherCondition.of(current?.weatherCode ?: hourAt(now)?.weatherCode)
    val falls = when {
        rainOutlook(now, this, rainMeasured, named) !is RainOutlook.Raining -> Falls.Nothing
        isSnowAt(now) -> Falls.Snow
        else -> Falls.Rain
    }
    val today = now.atZone(zone).toLocalDate()
    fun day(date: LocalDate) = days.firstOrNull { it.date == date }
    return Sky.of(named, now, day(today), current?.isDay ?: true, falls, current?.windSpeed, current?.windDirection, day(today.minusDays(1)))
}

/** What comes down right now. */
enum class Falls { Nothing, Rain, Snow }
