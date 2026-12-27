package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertDao
import io.github.handsomevictor.weather.data.local.codesIn
import io.github.handsomevictor.weather.data.local.textOfCodes
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.FrenchZones

/**
 * The French alert zones of the places. They are saved with the place, because finding them takes some time, and because only the moment
 * in which the user adds a place knows its exact position.
 */
internal class PlaceZones(private val dao: AlertDao, private val zones: FrenchZones) {
    suspend fun of(place: Place): List<String> =
        saved(place) ?: dao.exactZonesOf(place.id)?.let(::codesIn) ?: zones.at(place.point, place.countryCode)

    /**
     * They are saved after the first look at the place. So null also means that the app has not looked for alerts there yet, or that
     * the place has moved since then.
     */
    suspend fun saved(place: Place): List<String>? {
        val text = dao.zonesOf(place.id)?.takeIf { it.startsWith(prefixOf(place)) } ?: return null
        return codesIn(text.removePrefix(prefixOf(place)))
    }

    /** What to save for the place. */
    fun textOf(place: Place, zones: List<String>): String = prefixOf(place) + textOfCodes(zones)

    /** Everything on which the zones depend. */
    private fun prefixOf(place: Place) = "${FrenchZones.EDITION} ${place.point.id} ${place.countryCode.orEmpty()}: "
}
