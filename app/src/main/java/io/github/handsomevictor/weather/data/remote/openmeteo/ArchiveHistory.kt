package io.github.handsomevictor.weather.data.remote.openmeteo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.climate.DayClimate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.LocalDate

/** The days from [from] to [to], both included, at one place. A whole year is about 160 KB, because snow depth comes by the hour. */
fun historyUrl(base: HttpUrl, point: GridPoint, from: LocalDate, to: LocalDate): HttpUrl = base.newBuilder()
    .addPathSegments("v1/archive")
    .addHistory(point)
    .addQueryParameter("start_date", from.toString())
    .addQueryParameter("end_date", to.toString())
    .build()

/** The last [days] days from the forecast API, for when the archive does not have them yet. Today is the last one in the answer. */
fun recentDaysUrl(base: HttpUrl, point: GridPoint, days: Int): HttpUrl = base.newBuilder()
    .addPathSegments("v1/forecast")
    .addHistory(point)
    .addQueryParameter("past_days", days.toString())
    .addQueryParameter("forecast_days", "1")
    .build()

private fun HttpUrl.Builder.addHistory(point: GridPoint) = this
    .addQueryParameter("latitude", point.latitudeText)
    .addQueryParameter("longitude", point.longitudeText)
    .addQueryParameter("timezone", "auto")
    .addQueryParameter("timeformat", "unixtime")
    .addQueryParameter(
        "daily",
        "temperature_2m_max,temperature_2m_min,temperature_2m_mean,precipitation_sum,snowfall_sum," +
            "wind_gusts_10m_max,sunshine_duration,daylight_duration",
    )
    .addQueryParameter("hourly", "snow_depth")

/** @param timezone the one of the place. */
data class History(val days: List<DayClimate>, val timezone: String?)

/** Reads an answer to one of the requests above, in the order of the answer. Impossible values become null. */
fun parseHistory(json: Json, text: String): History {
    val dto = json.decodeFromString<HistoryDto>(text)
    // Midnights in one fixed offset, also when the clocks change within the year.
    fun dayOf(seconds: Long) = Math.floorDiv(seconds + dto.utcOffsetSeconds, SECONDS_PER_DAY)

    val deepest = HashMap<Long, Double>()
    dto.hourly?.run {
        time.forEachIndexed { i, seconds ->
            val depth = snowDepth.at(i).within(SNOW_DEPTH_M) ?: return@forEachIndexed
            deepest[dayOf(seconds)] = maxOf(deepest[dayOf(seconds)] ?: 0.0, depth * 100)
        }
    }
    val days = dto.daily?.run {
        time.mapIndexed { i, seconds ->
            val day = dayOf(seconds)
            DayClimate(
                date = LocalDate.ofEpochDay(day),
                maxTemperature = max.at(i).within(TEMPERATURE),
                minTemperature = min.at(i).within(TEMPERATURE),
                meanTemperature = mean.at(i).within(TEMPERATURE),
                precipitation = precipitation.at(i).within(PRECIPITATION),
                snowfall = snowfall.at(i).within(SNOWFALL),
                snowDepth = deepest[day],
                windGusts = windGusts.at(i).within(WIND),
                sunshine = sunshine.at(i).within(DAY),
                daylight = daylight.at(i).within(DAY),
            )
        }
    }.orEmpty()
    return History(days, dto.timezone)
}

private const val SECONDS_PER_DAY = 86_400L
private val TEMPERATURE = -95.0..65.0
private val PRECIPITATION = 0.0..2_000.0
private val SNOWFALL = 0.0..500.0
private val WIND = 0.0..500.0
private val DAY = 0.0..SECONDS_PER_DAY.toDouble()

/** On glaciers the models say 30 m and more. That is ice, not snow. */
private val SNOW_DEPTH_M = 0.0..10.0

private fun List<Double?>?.at(index: Int): Double? = this?.getOrNull(index)
private fun Double?.within(range: ClosedFloatingPointRange<Double>): Double? = takeIf { it != null && it in range }

@Serializable
private class HistoryDto(
    @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int = 0,
    val timezone: String? = null,
    val daily: HistoryDailyDto? = null,
    val hourly: HistoryHourlyDto? = null,
)

@Serializable
private class HistoryDailyDto(
    val time: List<Long> = emptyList(),
    @SerialName("temperature_2m_max") val max: List<Double?>? = null,
    @SerialName("temperature_2m_min") val min: List<Double?>? = null,
    @SerialName("temperature_2m_mean") val mean: List<Double?>? = null,
    @SerialName("precipitation_sum") val precipitation: List<Double?>? = null,
    @SerialName("snowfall_sum") val snowfall: List<Double?>? = null,
    @SerialName("wind_gusts_10m_max") val windGusts: List<Double?>? = null,
    @SerialName("sunshine_duration") val sunshine: List<Double?>? = null,
    @SerialName("daylight_duration") val daylight: List<Double?>? = null,
)

@Serializable
private class HistoryHourlyDto(
    val time: List<Long> = emptyList(),
    @SerialName("snow_depth") val snowDepth: List<Double?>? = null,
)
