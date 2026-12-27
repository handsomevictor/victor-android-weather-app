package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE

/** The codes of French alert zones in one column: "29 2910". */
internal fun textOfCodes(zones: List<String>): String = zones.joinToString(" ")

internal fun codesIn(text: String): List<String> = text.split(' ').filter { it.isNotEmpty() }

/**
 * An alert that was found at the grid point of a place is for this place. Two places at one grid point can lie in two departments, such as
 * the two ends of a bridge over the Rhône, and each of them has only its own alerts. The same rule as in AlertComparison.
 *
 * @param zones of the place. Empty outside of France: there both have the same alerts.
 * @param alertId see AlertKey.id.
 */
internal fun isAlertFor(zones: List<String>, alertId: String): Boolean =
    zones.isEmpty() || zones.any { alertId.startsWith("$METEO_FRANCE|$it|") }

/** Both places are in France, but in other alert zones. */
internal fun PlaceRow.hasOtherAlertsThan(exactZones: String?): Boolean =
    !this.exactZones.isNullOrEmpty() && !exactZones.isNullOrEmpty() && this.exactZones != exactZones
