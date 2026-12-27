package io.github.handsomevictor.weather.core

import java.math.BigDecimal
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A position rounded to two decimals, about 1 km.
 *
 * This is the only kind of position that the app stores or sends. Code that talks to a data source
 * takes a [GridPoint], so an exact position cannot leave the phone by mistake.
 */
@ConsistentCopyVisibility
data class GridPoint private constructor(private val latitudeE2: Int, private val longitudeE2: Int) {
    val latitude: Double get() = latitudeE2 / 100.0
    val longitude: Double get() = longitudeE2 / 100.0

    /** Always two decimals and a dot, whatever the language of the phone is. */
    val latitudeText: String get() = BigDecimal.valueOf(latitudeE2.toLong(), 2).toPlainString()
    val longitudeText: String get() = BigDecimal.valueOf(longitudeE2.toLong(), 2).toPlainString()

    /** Key of all caches. Places close to each other share it. */
    val id: String get() = "$latitudeText,$longitudeText"

    fun distanceKm(other: GridPoint): Double {
        val lat1 = Math.toRadians(latitude)
        val lat2 = Math.toRadians(other.latitude)
        val a = sin((lat2 - lat1) / 2).pow(2) +
            cos(lat1) * cos(lat2) * sin(Math.toRadians(other.longitude - longitude) / 2).pow(2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    override fun toString() = id

    companion object {
        private const val EARTH_RADIUS_KM = 6371.0

        fun of(latitude: Double, longitude: Double): GridPoint {
            require(latitude in -90.0..90.0 && longitude.isFinite()) { "Not a position on Earth" }
            val turns = Math.floorMod((longitude * 100).roundToInt() + 18_000, 36_000) - 18_000
            return GridPoint((latitude * 100).roundToInt(), turns)
        }

        fun parse(id: String): GridPoint {
            val (latitude, longitude) = id.split(',')
            return of(latitude.toDouble(), longitude.toDouble())
        }
    }
}
