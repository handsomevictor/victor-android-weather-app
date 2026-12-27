package io.github.handsomevictor.weather.data.remote.openmeteo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.Trend
import io.github.handsomevictor.weather.domain.WeekTrend
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/** The long forecast of ECMWF: the difference to the usual weather, one value for each week. */
fun seasonalUrl(base: HttpUrl, point: GridPoint): HttpUrl = base.newBuilder()
    .addPathSegments("v1/seasonal")
    .addQueryParameter("latitude", point.latitudeText)
    .addQueryParameter("longitude", point.longitudeText)
    .addQueryParameter("timezone", "auto")
    .addQueryParameter("weekly", "temperature_2m_anomaly,precipitation_anomaly")
    .build()

/** Reads an answer of the seasonal API. Impossible values become null, and weeks without any value are left out. */
fun parseSeasonal(json: Json, text: String, fetchedAt: Instant): Trend {
    val dto = json.decodeFromString<SeasonalDto>(text)
    val zone = try {
        ZoneId.of(dto.timezone)
    } catch (_: DateTimeException) {
        ZoneOffset.ofTotalSeconds(dto.utcOffsetSeconds)
    }
    val weeks = dto.weekly.time.mapIndexed { i, date ->
        WeekTrend(
            // The weeks of the source go from Monday to Sunday in UTC. It writes the first moment of a week as a date at the place, and
            // west of Greenwich that is still the Sunday before.
            start = LocalDate.parse(date).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY)),
            temperature = dto.weekly.temperature?.getOrNull(i)?.takeIf { it in -40.0..40.0 },
            precipitation = dto.weekly.precipitation?.getOrNull(i)?.takeIf { it in -2_000.0..2_000.0 },
        )
    }
    return Trend(zone, fetchedAt, weeks.filter { it.temperature != null || it.precipitation != null })
}

@Serializable
private class SeasonalDto(
    val timezone: String = "GMT",
    @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int = 0,
    val weekly: WeeklyDto,
)

@Serializable
private class WeeklyDto(
    val time: List<String>,
    @SerialName("temperature_2m_anomaly") val temperature: List<Double?>? = null,
    @SerialName("precipitation_anomaly") val precipitation: List<Double?>? = null,
)
