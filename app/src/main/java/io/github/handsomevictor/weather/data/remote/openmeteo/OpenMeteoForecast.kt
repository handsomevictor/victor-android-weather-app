package io.github.handsomevictor.weather.data.remote.openmeteo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.CurrentConditions
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.HourForecast
import io.github.handsomevictor.weather.domain.QuarterHourForecast
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** How much to ask for. A widget needs about 1 KB, the main screen about 16 KB. */
enum class ForecastDetail { Full, Widget }

/**
 * One request for everything about one place. Times are UTC seconds, because local times are
 * ambiguous when daylight saving time ends.
 */
fun forecastUrl(base: HttpUrl, point: GridPoint, detail: ForecastDetail): HttpUrl = base.newBuilder()
    .addPathSegments("v1/forecast")
    .addQueryParameter("latitude", point.latitudeText)
    .addQueryParameter("longitude", point.longitudeText)
    .addQueryParameter("timezone", "auto")
    .addQueryParameter("timeformat", "unixtime")
    .apply {
        when (detail) {
            ForecastDetail.Full -> {
                addQueryParameter("forecast_days", "16")
                // For the comparison with yesterday.
                addQueryParameter("past_days", "1")
                addQueryParameter("forecast_minutely_15", "48")
                addQueryParameter(
                    "current",
                    "temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_direction_10m," +
                        "wind_gusts_10m,relative_humidity_2m,precipitation,pressure_msl",
                )
                addQueryParameter("hourly", "temperature_2m,precipitation_probability,precipitation,weather_code,visibility")
                addQueryParameter("minutely_15", "precipitation")
                addQueryParameter(
                    "daily",
                    "temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max," +
                        "precipitation_sum,sunrise,sunset,uv_index_max",
                )
            }
            ForecastDetail.Widget -> {
                // More than a widget shows, so that it is still full after 12 hours without a connection.
                addQueryParameter("forecast_hours", "24")
                addQueryParameter("forecast_days", "7")
                // Close to the polar circle, the sun of yesterday can set after midnight.
                addQueryParameter("past_days", "1")
                // For the sentence about rain. It looks 8 hours ahead.
                addQueryParameter("forecast_minutely_15", "36")
                addQueryParameter(
                    "current",
                    "temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_direction_10m,relative_humidity_2m",
                )
                addQueryParameter("hourly", "temperature_2m,precipitation_probability,precipitation,weather_code")
                addQueryParameter("minutely_15", "precipitation")
                addQueryParameter(
                    "daily",
                    "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max",
                )
            }
        }
    }
    .build()

/**
 * Reads an answer of the forecast API. Missing fields and impossible values become null, and hours
 * or days without any data at the end of the range are left out.
 */
fun parseForecast(json: Json, text: String, fetchedAt: Instant): Forecast {
    val dto = json.decodeFromString<ForecastDto>(text)
    // Days are midnights in one fixed offset, also when the clocks change within the forecast.
    val offset = ZoneOffset.ofTotalSeconds(dto.utcOffsetSeconds)
    return Forecast(
        zone = try {
            ZoneId.of(dto.timezone)
        } catch (_: DateTimeException) {
            offset
        },
        fetchedAt = fetchedAt,
        current = dto.current?.let {
            CurrentConditions(
                time = Instant.ofEpochSecond(it.time),
                temperature = it.temperature.within(TEMPERATURE),
                apparentTemperature = it.apparentTemperature.within(-120.0..90.0),
                weatherCode = it.weatherCode.code(),
                isDay = it.isDay != 0.0,
                windSpeed = it.windSpeed.within(WIND),
                windDirection = it.windDirection.within(0.0..360.0)?.roundToInt(),
                windGusts = it.windGusts.within(WIND),
                humidity = it.humidity.within(PERCENT)?.roundToInt(),
                precipitation = it.precipitation.within(PRECIPITATION),
                pressure = it.pressure.within(800.0..1100.0),
            )
        },
        hours = dto.hourly?.run {
            time.mapIndexed { i, seconds ->
                // The source gives precipitation for the hour that ends at a time. We want the hour that starts then.
                HourForecast(
                    time = Instant.ofEpochSecond(seconds),
                    temperature = temperature.at(i).within(TEMPERATURE),
                    precipitationProbability = probability.at(i + 1).within(PERCENT)?.roundToInt(),
                    precipitation = precipitation.at(i + 1).within(PRECIPITATION),
                    weatherCode = weatherCode.at(i).code(),
                    visibility = visibility.at(i).within(0.0..500_000.0),
                )
            }.dropLastWhile { it.temperature == null }
        }.orEmpty(),
        quarterHours = dto.minutely?.run {
            time.mapIndexed { i, seconds ->
                QuarterHourForecast(Instant.ofEpochSecond(seconds - SECONDS_PER_QUARTER), precipitation.at(i).within(PRECIPITATION))
            }.dropLastWhile { it.precipitation == null }
        }.orEmpty(),
        days = dto.daily?.run {
            time.mapIndexed { i, seconds ->
                // Polar night: both are midnight. Polar day: they are a whole day apart.
                val rise = sunrise.at(i)?.toLong()
                val set = sunset.at(i)?.toLong()
                val daylight = if (rise != null && set != null) set - rise else null
                val sunMoves = daylight != null && daylight in 1..<SECONDS_PER_DAY
                DayForecast(
                    date = Instant.ofEpochSecond(seconds).atOffset(offset).toLocalDate(),
                    weatherCode = weatherCode.at(i).code(),
                    maxTemperature = max.at(i).within(TEMPERATURE),
                    minTemperature = min.at(i).within(TEMPERATURE),
                    precipitationProbability = probability.at(i).within(PERCENT)?.roundToInt(),
                    precipitation = precipitation.at(i).within(PRECIPITATION),
                    sunrise = rise?.takeIf { sunMoves }?.let(Instant::ofEpochSecond),
                    sunset = set?.takeIf { sunMoves }?.let(Instant::ofEpochSecond),
                    sunIsUpAllDay = if (daylight == null || sunMoves) null else daylight > 0,
                    uvIndex = uvIndex.at(i).within(0.0..30.0),
                )
            }.dropLastWhile { it.maxTemperature == null && it.minTemperature == null }
        }.orEmpty(),
    )
}

private const val SECONDS_PER_DAY = 86_400L
private const val SECONDS_PER_QUARTER = 900L
private val TEMPERATURE = -95.0..65.0
private val WIND = 0.0..500.0
private val PERCENT = 0.0..100.0
private val PRECIPITATION = 0.0..2_000.0

private fun List<Double?>?.at(index: Int): Double? = this?.getOrNull(index)
private fun Double?.within(range: ClosedFloatingPointRange<Double>): Double? = takeIf { it != null && it in range }
private fun Double?.code(): Int? = within(0.0..99.0)?.roundToInt()

@Serializable
private class ForecastDto(
    val timezone: String = "GMT",
    @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int = 0,
    val current: CurrentDto? = null,
    val hourly: HourlyDto? = null,
    @SerialName("minutely_15") val minutely: MinutelyDto? = null,
    val daily: DailyDto? = null,
)

@Serializable
private class CurrentDto(
    val time: Long,
    @SerialName("temperature_2m") val temperature: Double? = null,
    @SerialName("apparent_temperature") val apparentTemperature: Double? = null,
    @SerialName("weather_code") val weatherCode: Double? = null,
    @SerialName("is_day") val isDay: Double? = null,
    @SerialName("wind_speed_10m") val windSpeed: Double? = null,
    @SerialName("wind_direction_10m") val windDirection: Double? = null,
    @SerialName("wind_gusts_10m") val windGusts: Double? = null,
    @SerialName("relative_humidity_2m") val humidity: Double? = null,
    val precipitation: Double? = null,
    @SerialName("pressure_msl") val pressure: Double? = null,
)

@Serializable
private class HourlyDto(
    val time: List<Long> = emptyList(),
    @SerialName("temperature_2m") val temperature: List<Double?>? = null,
    @SerialName("precipitation_probability") val probability: List<Double?>? = null,
    val precipitation: List<Double?>? = null,
    @SerialName("weather_code") val weatherCode: List<Double?>? = null,
    val visibility: List<Double?>? = null,
)

@Serializable
private class MinutelyDto(val time: List<Long> = emptyList(), val precipitation: List<Double?>? = null)

@Serializable
private class DailyDto(
    val time: List<Long> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Double?>? = null,
    @SerialName("temperature_2m_max") val max: List<Double?>? = null,
    @SerialName("temperature_2m_min") val min: List<Double?>? = null,
    @SerialName("precipitation_probability_max") val probability: List<Double?>? = null,
    @SerialName("precipitation_sum") val precipitation: List<Double?>? = null,
    val sunrise: List<Double?>? = null,
    val sunset: List<Double?>? = null,
    @SerialName("uv_index_max") val uvIndex: List<Double?>? = null,
)
