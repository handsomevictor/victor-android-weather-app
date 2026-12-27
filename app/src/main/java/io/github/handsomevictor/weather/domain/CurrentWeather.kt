package io.github.handsomevictor.weather.domain

import java.time.Duration
import java.time.Instant

/** Measurements of a real weather station. Units as in [Forecast]. */
data class StationObservation(
    val stationId: String,
    val stationName: String,
    val distanceKm: Double,
    val time: Instant,
    val temperature: Double? = null,
    val windSpeed: Double? = null,
    val windDirection: Int? = null,
    val windGusts: Double? = null,
    val humidity: Int? = null,
    /** In the last 6 minutes. */
    val precipitation: Double? = null,
    val pressure: Double? = null,
)

/** The conditions to show, and the station that measured the temperature. No station means model values. */
data class CurrentWeather(val conditions: CurrentConditions, val station: StationObservation?) {
    val rainMeasured: Boolean get() = (station?.precipitation ?: 0.0) > 0
}

/**
 * Uses the station when it is close and its data is recent. A value that the station does not measure
 * comes from the model. Without a temperature the station is not used at all, because the temperature
 * is what the app names the station for.
 */
fun chooseCurrentWeather(model: CurrentConditions?, observation: StationObservation?, now: Instant): CurrentWeather? {
    val station = observation?.takeIf {
        it.temperature != null &&
            it.distanceKm <= MAX_STATION_DISTANCE_KM &&
            Duration.between(it.time, now) <= MAX_OBSERVATION_AGE &&
            Duration.between(now, it.time) <= MAX_CLOCK_ERROR
    }
    if (station == null) return model?.let { CurrentWeather(it, null) }
    val base = model ?: CurrentConditions(time = station.time, temperature = null)
    // Speed, direction and gusts belong together, so they never come from two sources.
    val measuresWind = station.windSpeed != null
    return CurrentWeather(
        conditions = base.copy(
            temperature = station.temperature,
            windSpeed = if (measuresWind) station.windSpeed else base.windSpeed,
            windDirection = if (measuresWind) station.windDirection else base.windDirection,
            windGusts = if (measuresWind) station.windGusts else base.windGusts,
            humidity = station.humidity ?: base.humidity,
            precipitation = station.precipitation ?: base.precipitation,
            pressure = station.pressure ?: base.pressure,
        ),
        station = station,
    )
}

const val MAX_STATION_DISTANCE_KM = 15.0
private val MAX_OBSERVATION_AGE: Duration = Duration.ofMinutes(30)
private val MAX_CLOCK_ERROR: Duration = Duration.ofMinutes(10)
