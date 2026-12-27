package io.github.handsomevictor.weather.ui.components

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.WeatherCondition.*
import io.github.handsomevictor.weather.domain.canSnow

/** Also used by the widgets. */
@DrawableRes
fun WeatherCondition.icon(isDay: Boolean = true): Int = when (this) {
    Clear -> if (isDay) R.drawable.ic_weather_clear_day else R.drawable.ic_weather_clear_night
    MostlyClear, PartlyCloudy -> if (isDay) R.drawable.ic_weather_partly_day else R.drawable.ic_weather_partly_night
    Overcast -> R.drawable.ic_weather_overcast
    Fog -> R.drawable.ic_weather_fog
    Drizzle, LightRain -> R.drawable.ic_weather_light_rain
    Rain, HeavyRain -> R.drawable.ic_weather_heavy_rain
    FreezingRain -> R.drawable.ic_weather_sleet
    LightSnow, Snow, HeavySnow -> R.drawable.ic_weather_snow
    Thunderstorm, ThunderstormWithHail -> R.drawable.ic_weather_thunder
}

@get:StringRes
val WeatherCondition.label: Int
    get() = when (this) {
        Clear -> R.string.weather_clear
        MostlyClear -> R.string.weather_mostly_clear
        PartlyCloudy -> R.string.weather_partly_cloudy
        Overcast -> R.string.weather_overcast
        Fog -> R.string.weather_fog
        Drizzle -> R.string.weather_drizzle
        FreezingRain -> R.string.weather_freezing_rain
        LightRain -> R.string.weather_light_rain
        Rain -> R.string.weather_rain
        HeavyRain -> R.string.weather_heavy_rain
        LightSnow -> R.string.weather_light_snow
        Snow -> R.string.weather_snow
        HeavySnow -> R.string.weather_heavy_snow
        Thunderstorm -> R.string.weather_thunderstorm
        ThunderstormWithHail -> R.string.weather_thunderstorm_hail
    }

/** "Chance of rain", because nobody knows what a percentage alone is about. @param canSnow then the name says so. */
@StringRes
fun nameOfChance(canSnow: Boolean): Int = if (canSnow) R.string.chance_rain_or_snow else R.string.chance_rain

/** The same as [nameOfChance], for the middle of a sentence. */
@StringRes
fun nameOfChanceInSentence(canSnow: Boolean): Int =
    if (canSnow) R.string.chance_rain_or_snow_in_sentence else R.string.chance_rain_in_sentence

/** What a screen reader says for one [day] of the next ones. [name] is what the day is called. */
fun Resources.describe(day: DayForecast, name: String, unit: TemperatureUnit): String {
    fun Double?.format() = this?.let { formatTemperature(it, unit) } ?: getString(R.string.weather_no_value)
    val condition = WeatherCondition.of(day.weatherCode)?.let { getString(it.label) }
    val chance = day.precipitationProbability?.let { getString(R.string.chance_value, getString(nameOfChanceInSentence(day.canSnow)), it) }
    val weather = if (condition != null && chance != null) {
        getString(R.string.days_weather_and_chance_spoken, condition, chance)
    } else {
        condition ?: chance ?: getString(R.string.weather_no_value)
    }
    return getString(R.string.days_description, name, weather, day.minTemperature.format(), day.maxTemperature.format())
}

/** Which colour the icon gets. */
enum class Accent { Rain, Sun, Neutral }

val WeatherCondition.accent: Accent
    get() = when (this) {
        Clear, MostlyClear -> Accent.Sun
        PartlyCloudy, Overcast, Fog -> Accent.Neutral
        else -> Accent.Rain
    }
