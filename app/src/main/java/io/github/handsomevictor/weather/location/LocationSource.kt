package io.github.handsomevictor.weather.location

import io.github.handsomevictor.weather.core.GridPoint
import java.util.Locale

/** @param uncertaintyKm the phone can be this far away from [point]. */
data class Position(val point: GridPoint, val uncertaintyKm: Double)

fun interface LocationSource {
    /**
     * Where the phone is, or null when that cannot be found out: no permission, location switched
     * off, or no signal.
     *
     * @param background accept a position that is up to 2 hours old without asking for a new one.
     */
    suspend fun locate(background: Boolean): Position?

    /** False when the user does not want the app to know where the phone is. */
    fun isAllowed(): Boolean = true
}

/**
 * @param isNearby this is only a town in the area: "Near Paris". Its country is not known then, because the border can be in between, and the
 *   alerts depend on it.
 */
data class PlaceName(
    val name: String, val region: String?, val country: String?, val countryCode: String?, val isNearby: Boolean = false,
) {
    /** What is saved as the language of this name, see [NEARBY]. */
    fun savedLanguage(locale: Locale): String = if (isNearby) NEARBY + locale.language else locale.language

    companion object {
        /** In front of the language of a saved name that says "Near Paris", so that the app looks for a better one the next time. */
        const val NEARBY = "near-"
    }
}

fun interface PlaceNames {
    /** Null when the phone has no service for this, or when that one does not know it. */
    suspend fun nameOf(point: GridPoint): PlaceName?
}
