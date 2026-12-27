package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertReport
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import java.text.Normalizer

/** The issuer of all French alerts, whatever the way by which they come. */
const val METEO_FRANCE = "meteofrance"

const val METEO_FRANCE_NAME = "Météo-France"

private val PHENOMENA = mapOf(
    "1" to Phenomenon.Wind,
    "2" to Phenomenon.Rain,
    "3" to Phenomenon.Thunderstorm,
    "4" to Phenomenon.Flood,
    "5" to Phenomenon.SnowIce,
    "6" to Phenomenon.Heat,
    "7" to Phenomenon.Cold,
    "8" to Phenomenon.Avalanche,
    "9" to Phenomenon.Waves,
)

/**
 * What the bulletin says about [zones], and which of the [known] alerts are over because of it, also in other zones. An alert is only
 * over when the bulletin knows its zone and reaches until its end.
 */
fun Bulletin.report(zones: Collection<String>, known: Collection<Alert>, names: FrenchZones): AlertReport {
    val alerts = zones.distinct().flatMap { zone ->
        this.zones[zone]?.phenomena.orEmpty().map { (phenomenon, warning) -> alert(zone, names.nameOf(zone), phenomenon, warning) }
    }
    val ended = known.filter { alert ->
        val zone = this.zones[alert.key.area]
        alert.key.issuer == METEO_FRANCE && zone != null && alert.end <= zone.end &&
            zone.phenomena.keys.none { keyOf(alert.key.area, it) == alert.key }
    }
    return AlertReport(alerts, ended.associate { it.key to updatedAt })
}

/** A phenomenon that is added some day is better shown without its name than not at all. */
private fun keyOf(zone: String, phenomenon: String): AlertKey {
    val known = PHENOMENA[phenomenon]
    return AlertKey(METEO_FRANCE, zone, known ?: Phenomenon.Other, event = if (known == null) phenomenon else "")
}

private fun Bulletin.alert(zone: String, name: String, phenomenon: String, warning: Warning): Alert {
    return Alert(
        key = keyOf(zone, phenomenon),
        level = warning.periods.maxOf { it.level },
        areaName = name,
        start = warning.periods.first().start,
        end = warning.periods.last().end,
        sourceTime = updatedAt,
        issuerName = METEO_FRANCE_NAME,
        periods = warning.periods,
        texts = listOfNotNull(warning.text),
        link = pageOf(zone, name),
    )
}

/** The page of the department. Its address is the name, with two exceptions (all 96 were tried). */
internal fun pageOf(zone: String, name: String): String {
    val page = when (zone) {
        "90" -> "terr-de-belfort"
        "93" -> "seine-st-denis"
        else -> Normalizer.normalize(name, Normalizer.Form.NFD).filter { it.code < 128 }.lowercase().replace(Regex("[^a-z]+"), "-")
    }
    return "https://vigilance.meteofrance.fr/fr/$page"
}
