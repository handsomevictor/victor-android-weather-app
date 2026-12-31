package io.github.handsomevictor.weather.widget

import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.domain.WeatherCondition as Is
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Weather that shows what a widget can look like, for the list of widgets on the phone, for the gallery and for the tests.
 *
 * @param hour when it is, on 23 December in Paris. The sun rises at 8:42 and sets at 16:57.
 */
enum class SampleWeather(
    internal val hour: Int,
    internal val temperatures: List<Int>,
    internal val chances: List<Int>,
    internal val conditions: List<Is>,
    internal val rain: RainOutlook,
    internal val windSpeed: Double,
    internal val uvIndex: Double = 1.0,
    internal val minute: Int = 5,
) {
    Showers(
        13, listOf(9, 10, 10, 9, 8, 7, 6, 6, 5, 5, 4, 4), listOf(0, 5, 30, 70, 85, 60, 25, 10, 5, 0, 0, 0),
        listOf(Is.PartlyCloudy, Is.PartlyCloudy, Is.LightRain, Is.Rain, Is.Rain, Is.LightRain, Is.Overcast, Is.PartlyCloudy, Is.Clear, Is.Clear, Is.Clear, Is.Clear),
        RainOutlook.Starts(at(15, 30), Duration.ofHours(3)), windSpeed = 14.0,
    ),
    Rain(
        13, listOf(6, 6, 7, 7, 6, 5, 4, 4, 4, 3, 3, 3), listOf(90, 70, 90, 80, 40, 20, 10, 10, 0, 0, 0, 0),
        listOf(Is.LightRain, Is.LightRain, Is.Rain, Is.LightRain, Is.Drizzle, Is.Overcast, Is.Overcast, Is.PartlyCloudy, Is.PartlyCloudy, Is.Clear, Is.Clear, Is.Clear),
        RainOutlook.Raining(at(17)), windSpeed = 18.0,
    ),
    ClearDay(
        10, listOf(17, 19, 21, 23, 24, 24, 23, 21, 19, 18, 17, 16), List(12) { 0 }, List(12) { if (it == 3) Is.MostlyClear else Is.Clear }, RainOutlook.Dry, windSpeed = 9.0, uvIndex = 6.2,
    ),
    Sunset(
        16, listOf(12, 11, 9, 8, 7, 7, 6, 6, 5, 5, 5, 4), List(12) { 0 }, List(12) { if (it < 2) Is.MostlyClear else Is.Clear }, RainOutlook.Dry, windSpeed = 6.0, minute = 45,
    ),
    ClearNight(
        22, listOf(-2, -3, -4, -5, -5, -6, -6, -7, -7, -7, -6, -5), List(12) { 0 }, List(12) { Is.Clear }, RainOutlook.Dry, windSpeed = 4.0,
    ),
    Snow(
        9, listOf(-1, -1, 0, 0, 0, -1, -2, -3, -4, -4, -5, -5), listOf(85, 90, 90, 75, 60, 45, 25, 15, 5, 0, 0, 0),
        listOf(Is.Snow, Is.HeavySnow, Is.Snow, Is.Snow, Is.LightSnow, Is.LightSnow, Is.Overcast, Is.Overcast, Is.PartlyCloudy, Is.Clear, Is.Clear, Is.Clear),
        RainOutlook.Raining(at(15)), windSpeed = 22.0,
    ),
    Overcast(
        11, listOf(10, 11, 11, 12, 11, 11, 10, 10, 10, 9, 9, 9), listOf(8, 10, 12, 15, 15, 12, 10, 8, 8, 5, 5, 5), List(12) { Is.Overcast }, RainOutlook.Dry, windSpeed = 12.0,
    ),
    Storm(
        18, listOf(27, 25, 22, 21, 21, 20, 20, 19, 19, 19, 18, 18), listOf(100, 100, 90, 70, 50, 40, 30, 20, 10, 5, 5, 0),
        listOf(Is.ThunderstormWithHail, Is.Thunderstorm, Is.HeavyRain, Is.Rain, Is.LightRain, Is.LightRain, Is.Drizzle, Is.Overcast, Is.Overcast, Is.PartlyCloudy, Is.Clear, Is.Clear),
        RainOutlook.Raining(null, lasting = true), windSpeed = 63.0,
    ),
    Fog(
        8, listOf(3, 3, 4, 5, 6, 7, 7, 7, 6, 5, 4, 4), List(12) { 5 }, List(12) { if (it < 3) Is.Fog else Is.PartlyCloudy }, RainOutlook.Dry, windSpeed = 2.0,
    ),
}

fun sampleContent(state: WidgetState = WidgetState.Fresh, weather: SampleWeather = SampleWeather.Showers, place: String? = "Paris"): WidgetContent {
    val now = at(weather.hour, weather.minute)
    if (state == WidgetState.Loading || state == WidgetState.Expired) return WidgetContent(state, now, PARIS)
    val condition = weather.conditions.first()
    val today = DayForecast(
        DAY, weatherCode = 0, weather.temperatures.max() + 1.0, weather.temperatures.min() - 1.0, weather.chances.max(),
        sunrise = at(8, 42), sunset = at(16, 57), uvIndex = weather.uvIndex,
    )
    fun isDay(time: Instant) = Duration.between(at(0), time).toMinutes() % (24 * 60) in 522..1016
    fun day(later: Int, code: Int, low: Int, high: Int, chance: Int) = DayForecast(
        DAY.plusDays(later.toLong()), code, weather.temperatures.first() + high.toDouble(), weather.temperatures.first() + low.toDouble(), chance,
        sunrise = at(8, 42) + Duration.ofDays(later.toLong()), sunset = at(16, 57) + Duration.ofDays(later.toLong()),
    )
    return WidgetContent(
        state, now, PARIS, place,
        temperature = weather.temperatures.first().toDouble(),
        feelsLike = weather.temperatures.first() - 3.0,
        condition = condition,
        isDay = isDay(now),
        sky = Sky.of(condition, now, today, isDay = true, windSpeed = weather.windSpeed, windDirection = 250).takeIf { state == WidgetState.Fresh },
        today = today,
        windSpeed = weather.windSpeed,
        humidity = 82,
        rain = weather.rain,
        isSnow = condition.isSnow,
        hours = weather.temperatures.indices.map { index ->
            val time = at(weather.hour) + Duration.ofHours(index.toLong())
            WidgetHour(ChartHour(time, weather.temperatures[index].toDouble(), weather.chances[index], canSnow = condition.isSnow), weather.conditions[index], isDay(time))
        },
        days = listOf(
            day(1, code = 61, low = -3, high = 2, chance = 70), day(2, code = 3, low = -4, high = 1, chance = 20), day(3, code = 0, low = -7, high = -1, chance = 0),
            day(4, code = 2, low = -5, high = 3, chance = 5), day(5, code = 80, low = -1, high = 4, chance = 55),
        ),
    )
}

private val PARIS: ZoneId = ZoneId.of("Europe/Paris")
private val DAY: LocalDate = LocalDate.of(2026, 12, 23)
private fun at(hour: Int, minute: Int = 0): Instant = DAY.atTime(hour, minute).atZone(PARIS).toInstant()
