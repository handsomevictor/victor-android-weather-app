package io.github.handsomevictor.weather.location

import io.github.handsomevictor.weather.core.GridPoint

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
}

data class PlaceName(val name: String, val region: String?, val country: String?, val countryCode: String?)

fun interface PlaceNames {
    /** Null when the phone has no service for this. Then the app says "Current location". */
    suspend fun nameOf(point: GridPoint): PlaceName?
}
