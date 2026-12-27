package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE
import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE_NAME
import io.github.handsomevictor.weather.data.remote.vigilance.pageOf
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Outline
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Without those that a newer message has replaced or cancelled. */
fun List<CapMessage>.inForce(): List<CapMessage> {
    val replaced = flatMap { it.references }.toSet()
    return filter { it.id !in replaced && (it.type == "Alert" || it.type == "Update") }
}

/**
 * Finds the alerts for a place in the messages of its [Cell].
 *
 * Alerts of Météo-France get the same keys as those that come directly from it. So nothing is repeated when the app changes
 * between the two ways. A place in France only has alerts of Météo-France, matched by the name of the department.
 */
class CapAlerts(private val zones: FrenchZones) {
    /**
     * @param frenchZones of the place, see [FrenchZones.at]. Empty outside of France.
     * @param missing messages that count only when none of [messages] is about the same.
     */
    fun at(place: Place, frenchZones: List<String>, messages: List<CapMessage>, missing: List<CapMessage> = emptyList()): List<Alert> {
        val certain = messages.map { it.id }.toSet()
        val (listed, others) = (messages + missing).inForce().groupBy { it.idInAnyLanguage }.values
            .partition { twins -> twins.any { it.id in certain } }
        val found = listed.flatMap { found(it.asOne(), place, frenchZones) }
        val keys = found.map { it.alert.key }.toSet()
        return (found + others.flatMap { found(it.asOne(), place, frenchZones) }.filter { it.alert.key !in keys }).withoutNeighbours()
    }

    /** One message by one, so that a strange one never hides the others. */
    private fun found(message: CapMessage, place: Place, frenchZones: List<String>): List<Found> = try {
        val isFrench = message.isFrench
        val events = if (frenchZones.isEmpty() || isFrench) message.events() else emptyList()
        events.mapNotNull { event ->
            val area = when {
                frenchZones.isEmpty() -> event.areaAt(place.point)
                else -> event.areas.firstOrNull { codeOf(it, place) == frenchZones.first() }
            }
            val department = area?.takeIf { isFrench }?.let { codeOf(it, place) }
            when {
                area == null -> null
                department == null -> Found(event.alert(area, place), isAround = area.contains(place.point))
                else -> event.frenchAlert(department, frenchZones)?.let { Found(it, isAround = true) }
            }
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    /** The message has names, no codes that Météo-France uses elsewhere. */
    private fun codeOf(area: CapArea, place: Place): String? =
        zones.codeOf(area.name) ?: if (area.contains(place.point)) zones.at(place.point, countryCode = null).firstOrNull() else null

    /** Null when the place is not at the sea and the alert is only for the coast. */
    private fun CapEvent.frenchAlert(department: String, zonesOfPlace: List<String>): Alert? {
        val zone = if (phenomenon == Phenomenon.Waves) department + FrenchZones.COASTAL else department
        if (zonesOfPlace.isNotEmpty() && zone !in zonesOfPlace) return null
        val name = zones.nameOf(zone)
        return alert(AlertKey(METEO_FRANCE, zone, phenomenon, otherName), name, METEO_FRANCE_NAME, pageOf(zone, name))
    }

    private fun CapEvent.alert(area: CapArea, place: Place): Alert {
        // The area of an update can be a little different. Without a fixed code only the place itself never changes.
        val key = AlertKey(message.sender, area.code ?: AlertKey.areaAround(place.id), phenomenon, otherName)
        // Germany calls every area the same.
        val name = area.name.takeUnless { it == "polygonal event area" } ?: place.name.ifEmpty { area.name }
        // In China it is a person, and the sender is the office.
        val office = message.sender.takeIf { message.isFromChina }?.replace('_', ' ')
        val issuer = office ?: infos.firstNotNullOfOrNull { it.senderName } ?: message.sender
        val link = infos.firstNotNullOfOrNull { it.web }?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return alert(key, if (area.aboveMetres == null) name else "$name, ≥ ${area.aboveMetres} m", issuer, link)
    }

    private fun CapEvent.alert(key: AlertKey, areaName: String, issuer: String, link: String?) = Alert(
        key = key,
        level = times.level,
        areaName = areaName,
        start = times.start,
        end = times.end,
        sourceTime = message.sent,
        issuerName = issuer,
        texts = infos.map { OfficialText(it.language, it.name.ifEmpty { null }, it.headline, it.description, it.instruction) },
        link = link,
        isBestEffort = true,
        isEndKnown = times.isEndKnown,
    )
}

/**
 * Russia and Kazakhstan send every language as a message of its own. Their ids are the same up to the last letters, as in
 * "2.49.0.1.643.0.20261224.001736.0283092.00.EN".
 */
private val CapMessage.idInAnyLanguage: String
    get() {
        val language = infos.map { it.language.substringBefore('-') }.distinct().singleOrNull() ?: return id
        val isInId = id.endsWith(language, ignoreCase = true) && id.dropLast(language.length).lastOrNull() in setOf('.', '-')
        return if (isInId) sender + " " + id.dropLast(language.length) else id
    }

/** All texts in one message, the English one first. */
private fun List<CapMessage>.asOne(): CapMessage = singleOrNull()
    ?: flatMap { it.infos }.sortedBy { !it.language.startsWith("en", ignoreCase = true) }.let { first().copy(infos = it) }

/** @property isAround false when the place is only close to the area. */
private class Found(val alert: Alert, val isAround: Boolean)

/**
 * An area close to the place counts because the position is not exact. That is no reason any more when the area around the place has
 * an alert of the same kind: in New York the wind of the city can end hours before the wind of the harbour. Only a worse one counts.
 */
private fun List<Found>.withoutNeighbours(): List<Alert> = filter { it.isAround || none(it::isNeighbourOf) }.map { it.alert }

private fun Found.isNeighbourOf(other: Found): Boolean = other.isAround && other.alert.level >= alert.level &&
    other.alert.key.issuer == alert.key.issuer && other.alert.key.phenomenon == alert.key.phenomenon &&
    alert.key.phenomenon != Phenomenon.Other

private val CapMessage.isFrench: Boolean
    get() = infos.any { info -> info.senderName.orEmpty().filter(Char::isLetter).equals("METEOFRANCE", ignoreCase = true) }

/** China has offices like "Beijing_Meteorological_Bureau". Others can have mail addresses with such a line. */
private val CapMessage.isFromChina: Boolean get() = '_' in sender && '@' !in sender

/** One event with its texts in all languages. A message can have several, and all of them once more for every language. */
private class CapEvent(val message: CapMessage, val infos: List<CapInfo>, val times: CapTimes) {
    /** The same ones in every language. */
    val areas: List<CapArea> get() = infos.first().areas

    private val named: Phenomenon? = infos.firstNotNullOfOrNull { phenomenonIn(it.name) }

    /** Never from the description: it can name several dangers, and also those of other alerts. */
    val phenomenon: Phenomenon = infos.firstNotNullOfOrNull { it.parameters[CapInfo.AWARENESS_TYPE] }?.let { phenomenonOf(it, named) }
        ?: named
        ?: infos.takeUnless { message.isFromChina }?.firstNotNullOfOrNull { it.phenomenonInHeadline }
        ?: Phenomenon.Flood.takeIf { message.sender == ENVIRONMENT_AGENCY }
        ?: Phenomenon.Other

    /** See [AlertKey.event]. */
    val otherName: String = infos.firstNotNullOfOrNull { info -> info.parameters[CapInfo.EVENT_CODE]?.let { EVENT_CODE.find(it) }?.value }
        ?: if (phenomenon == Phenomenon.Other) infos.first().name.lowercase() else ""

    /** Positions are rounded to 1 km and borders are simplified. So an area close to the place counts too, when none is around it. */
    fun areaAt(point: GridPoint): CapArea? = areas.firstOrNull { it.contains(point) } ?: areas.firstOrNull { it.isCloseTo(point) }
}

private fun CapMessage.events(): List<CapEvent> = infos
    .mapNotNull { info -> timesOf(info)?.takeUnless { info.isOver }?.let { it to info } }
    .groupBy({ it.first }, { it.second })
    .flatMap { (times, same) ->
        // The first one of every language is about the first event, the second one about the second event, and so on.
        val languages = same.groupBy { it.language }.values
        List(languages.maxOf { it.size }) { n -> CapEvent(this, languages.mapNotNull { it.getOrNull(n) }, times) }
    }
    // Earthquakes, missing persons and power cuts are not for a weather app.
    .filter { event -> event.phenomenon != Phenomenon.Other || event.infos.any { "Met" in it.categories } }

/** Australia calls some of them only "Weather", and says in the headline which one it is. */
private val CapInfo.name: String
    get() = parameters[CapInfo.ALERT_NAME]
        ?: headline?.takeIf { event == "Weather" }?.withoutPlaces(areas)?.ifEmpty { null }
        ?: event

/** Everybody can write anything in a headline. So only those count that are about the weather, or about a fire. */
private val CapInfo.phenomenonInHeadline: Phenomenon?
    get() = headline?.takeIf { "Met" in categories || "Fire" in categories }?.let { phenomenonIn(it.withoutPlaces(areas)) }

/** England has a service only for floods. It calls its messages "Issue" and "Update", without a headline. */
private const val ENVIRONMENT_AGENCY = "www.gov.uk/environment-agency"

/** Australia says only in the headline that a part of a warning is over. */
private val CapInfo.isOver: Boolean
    get() = urgency == "Past" || "AllClear" in responses || headline?.startsWith("Cancellation of ") == true

/** Null when it is green. */
private val CapInfo.level: AlertLevel?
    get() = when (parameters[CapInfo.AWARENESS_LEVEL]?.substringBefore(';')?.trim()?.toIntOrNull()) {
        1 -> null
        2 -> AlertLevel.Yellow
        3 -> AlertLevel.Orange
        4 -> AlertLevel.Red
        else -> when (severity) {
            "Extreme" -> AlertLevel.Red
            "Severe" -> AlertLevel.Orange
            // China has blue as well, below yellow. It is official too, so it is not left out.
            else -> AlertLevel.Yellow
        }
    }

/** @property end when nobody has said it: so long the app shows the alert, unless the server drops it before. */
private data class CapTimes(val start: Instant, val end: Instant, val isEndKnown: Boolean, val level: AlertLevel)

/** A parameter can be any text. */
private fun timeOrNull(text: String): Instant? = try {
    parseCapTime(text)
} catch (_: DateTimeException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

/** Null when it is no alert: green, or over before it begins. */
private fun CapMessage.timesOf(info: CapInfo): CapTimes? {
    val level = info.level ?: return null
    val start = info.onset ?: info.effective ?: sent
    val event = listOf(CapInfo.EVENT_ENDING_TIME, CapInfo.EVENT_END_TIME).firstNotNullOfOrNull { info.parameters[it]?.let(::timeOrNull) }
    val end = event ?: info.expires.takeUnless { hasEndOfMessageOnly }
    if (end != null) return CapTimes(start, end.orMidnight(), isEndKnown = true, level).takeIf { it.end > start }

    val lastValid = info.expires ?: (sent + LONGEST_WITHOUT_END)
    if (lastValid <= sent) return null
    // A flood "until further notice" can begin when its first message is not valid any more. The next message comes before that.
    return CapTimes(start, if (lastValid > start) lastValid else start + Duration.ofDays(1), isEndKnown = false, level)
}

/**
 * Nearly everywhere "expires" is the end of the event. In the USA and in Canada it is only the time until which the next message
 * comes, and in China it is 24, 60 or 72 hours after the message, whatever the text says.
 */
private val CapMessage.hasEndOfMessageOnly: Boolean
    get() = sender.endsWith("noaa.gov") || sender.endsWith("canada.ca") || isFromChina

/** 23:59 and 23:59:59 mean midnight. Otherwise there would be a gap before the next alert. */
private fun Instant.orMidnight(): Instant {
    val hour = truncatedTo(ChronoUnit.HOURS)
    return if (this >= hour + Duration.ofMinutes(59)) hour + Duration.ofHours(1) else this
}

internal fun CapArea.contains(point: GridPoint): Boolean =
    (borders.any { it.outline.isCrossedOddly(point) } || circles.any { it.kilometresFrom(point) <= 0 }) &&
        holes.none { it.outline.isCrossedOddly(point) }

private fun CapArea.isCloseTo(point: GridPoint): Boolean =
    (borders.any { it.outline.kilometresFrom(point) <= CLOSE_KM } || circles.any { it.kilometresFrom(point) <= CLOSE_KM }) &&
        holes.none { it.outline.isCrossedOddly(point) }

private val Ring.outline get() = Outline(latitudes.toDoubleArray(), longitudes.toDoubleArray())

private fun Circle.kilometresFrom(point: GridPoint) = GridPoint.of(latitude, longitude).distanceKm(point) - kilometres

private const val CLOSE_KM = 1.0

/** The longest time that offices in China write when they write one. */
private val LONGEST_WITHOUT_END: Duration = Duration.ofHours(72)

/** The office, the kind, "warning" or "advisory", and a number that stays the same in all messages about the event. */
private val EVENT_CODE = Regex("[A-Z]{4}\\.[A-Z]{2}\\.[A-Z]\\.[0-9]{4}(?=\\.)")
