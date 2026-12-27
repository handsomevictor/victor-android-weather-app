package io.github.handsomevictor.weather.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Temperatures in Celsius, wind in km/h, precipitation in mm, pressure in hPa, visibility in m. */
data class Forecast(
    val zone: ZoneId,
    val fetchedAt: Instant,
    val current: CurrentConditions?,
    val hours: List<HourForecast>,
    val quarterHours: List<QuarterHourForecast>,
    val days: List<DayForecast>,
)

data class CurrentConditions(
    val time: Instant,
    val temperature: Double?,
    val apparentTemperature: Double? = null,
    val weatherCode: Int? = null,
    val isDay: Boolean = true,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val windGusts: Double? = null,
    val humidity: Int? = null,
    val precipitation: Double? = null,
    val pressure: Double? = null,
)

/** Temperature at [time]. Precipitation and its probability in the hour that starts at [time]. */
data class HourForecast(
    val time: Instant,
    val temperature: Double?,
    val precipitationProbability: Int?,
    val precipitation: Double? = null,
    val weatherCode: Int? = null,
    val visibility: Double? = null,
)

/** Precipitation in the 15 minutes that start at [time]. */
data class QuarterHourForecast(val time: Instant, val precipitation: Double?)

data class DayForecast(
    val date: LocalDate,
    val weatherCode: Int?,
    val maxTemperature: Double?,
    val minTemperature: Double?,
    val precipitationProbability: Int?,
    val precipitation: Double? = null,
    /** Null when the sun does not rise and set on that day, see [sunIsUpAllDay]. */
    val sunrise: Instant? = null,
    val sunset: Instant? = null,
    /** True in polar day, false in polar night, null on all other days. */
    val sunIsUpAllDay: Boolean? = null,
    val uvIndex: Double? = null,
)
