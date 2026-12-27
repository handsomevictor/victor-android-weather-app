@file:UseSerializers(EpochSeconds::class, AlertPeriodJson::class, OfficialTextJson::class)

package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.core.EpochSeconds
import io.github.handsomevictor.weather.data.local.AlertPeriodJson
import io.github.handsomevictor.weather.data.local.OfficialTextJson
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.merged
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What Météo-France says about all of France at one time. Only what is not green is kept, so it is small enough to be saved. */
@Serializable
data class Bulletin(
    /** When it was published. */
    val updatedAt: Instant,
    /** The time for which it was made. The texts that belong to it have the same one or a later one. */
    val madeFor: Instant,
    /** Every zone that it knows. About a zone that is missing here it says nothing, that is not the same as green. */
    val zones: Map<String, ZoneWarnings>,
)

@Serializable
data class ZoneWarnings(
    /** The bulletin says nothing about the time after this. */
    val end: Instant,
    /** By the number that Météo-France gives to the phenomenon. */
    val phenomena: Map<String, Warning>,
)

@Serializable
data class Warning(
    val periods: List<AlertPeriod>,
    /** See [Bulletin.with]. */
    val text: OfficialText? = null,
) {
    val isSerious: Boolean get() = periods.any { it.level >= AlertLevel.Orange }
}

/**
 * The texts come in a file of their own, and there are often newer ones for the same map. They are only about serious alerts. An
 * old file stays available for days, and it must not be shown with a newer map.
 */
fun Bulletin.with(texts: BulletinTexts): Bulletin {
    if (texts.madeFor < madeFor) return this
    fun Warning.withText(zone: String, phenomenon: String) = if (isSerious) copy(text = texts.about(zone, phenomenon) ?: text) else this
    return copy(
        zones = zones.mapValues { (zone, warnings) ->
            warnings.copy(phenomena = warnings.phenomena.mapValues { (phenomenon, warning) -> warning.withText(zone, phenomenon) })
        },
    )
}

/**
 * Reads the file with the colours of the map. The API and the archive have the same one.
 *
 * Today and tomorrow are two periods of it, so an alert over midnight has two parts there. They become one here.
 */
fun parseBulletin(json: Json, text: String): Bulletin {
    val answer = json.decodeFromString<MapAnswer>(text)
    val zones = answer.product.periods
        .flatMap { period -> period.timelaps.domains.map { it to period } }
        .filter { (zone, _) -> zone.id != ALL_OF_FRANCE }
        .groupBy { (zone, _) -> zone.id }
        .mapValues { (_, parts) ->
            ZoneWarnings(
                end = parts.maxOf { (_, period) -> parseTime(period.end) },
                phenomena = parts.flatMap { (zone, period) -> zone.phenomena.map { it.id.content to it.periodsIn(period) } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, periods) -> Warning(periods.flatten().merged()) }
                    .filterValues { it.periods.isNotEmpty() },
            )
        }
    require(zones.isNotEmpty()) { "A bulletin without zones" }
    val updatedAt = parseTime(answer.product.updateTime)
    return Bulletin(updatedAt, answer.meta?.let { parseTime(it.productTime) } ?: updatedAt, zones)
}

private fun MapPhenomenon.periodsIn(period: MapPeriod): List<AlertPeriod> {
    val highest = levelOf(color) ?: return emptyList()
    val parts = parts.mapNotNull { part -> levelOf(part.color)?.let { AlertPeriod(parseTime(part.begin), parseTime(part.end), it) } }
    // A flood has no times of its own, only a colour. Then the whole period of the bulletin counts.
    val whole = AlertPeriod(parseTime(period.begin), parseTime(period.end), highest)
    return if (parts.any { it.level == highest }) parts else parts + whole
}

/** 1 is green. The numbers come as numbers in one place and as text in another one. */
private fun levelOf(color: JsonPrimitive): AlertLevel? {
    val number = color.content.toIntOrNull() ?: return null
    return when {
        number <= 1 -> null
        number == 2 -> AlertLevel.Yellow
        number == 3 -> AlertLevel.Orange
        else -> AlertLevel.Red
    }
}

/** Whole seconds, because more is not saved. Both "Z" and "+00:00" are used. */
internal fun parseTime(text: String): Instant = OffsetDateTime.parse(text).toInstant().truncatedTo(ChronoUnit.SECONDS)

/**
 * A newer bulletin should be there since long. Météo-France publishes at 6:00 and 16:00 at least, nearly always within ten
 * minutes. The time inside of the file can be some minutes earlier than that.
 */
fun Bulletin.isTooOld(now: Instant): Boolean {
    val latest = now - PATIENCE
    val today = latest.atZone(FRENCH_TIME).toLocalDate()
    val expected = listOf(today.minusDays(1), today)
        .flatMap { day -> PUBLICATIONS.map { day.atTime(it).atZone(FRENCH_TIME).toInstant() } }
        .last { it <= latest }
    return updatedAt < expected - EARLY
}

private const val ALL_OF_FRANCE = "FRA"
private val FRENCH_TIME = ZoneId.of("Europe/Paris")
private val PUBLICATIONS = listOf(LocalTime.of(6, 0), LocalTime.of(16, 0))
private val PATIENCE = Duration.ofMinutes(60)
private val EARLY = Duration.ofMinutes(15)

@Serializable
private class MapAnswer(val product: MapProduct, val meta: FileInfo? = null)

@Serializable
internal class FileInfo(@SerialName("product_datetime") val productTime: String)

@Serializable
private class MapProduct(@SerialName("update_time") val updateTime: String, val periods: List<MapPeriod>)

@Serializable
private class MapPeriod(
    @SerialName("begin_validity_time") val begin: String,
    @SerialName("end_validity_time") val end: String,
    val timelaps: MapZones,
)

@Serializable
private class MapZones(@SerialName("domain_ids") val domains: List<MapZone>)

@Serializable
private class MapZone(
    @SerialName("domain_id") val id: String,
    @SerialName("phenomenon_items") val phenomena: List<MapPhenomenon> = emptyList(),
)

@Serializable
private class MapPhenomenon(
    @SerialName("phenomenon_id") val id: JsonPrimitive,
    @SerialName("phenomenon_max_color_id") val color: JsonPrimitive,
    @SerialName("timelaps_items") val parts: List<MapPart> = emptyList(),
)

@Serializable
private class MapPart(
    @SerialName("begin_time") val begin: String,
    @SerialName("end_time") val end: String,
    @SerialName("color_id") val color: JsonPrimitive,
)
