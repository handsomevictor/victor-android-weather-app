package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** @param chinese null when nobody knows it. It can have traditional letters. */
data class Town(val name: String, val chinese: String?)

/**
 * All towns of the Earth with 1000 people or more, for a phone that has no service for the names of places. tools/cities/towns.py has made the
 * list. Nothing of it stays in the memory: it is large, and asked only after a move.
 */
class Towns(private val open: () -> InputStream) {
    private class Candidate(val line: String, val distanceKm: Double, val reachKm: Double, val area: String, val country: String, val isTown: Boolean) {
        /** Below 1 is inside of the town. */
        val share = distanceKm / reachKm

        /** The area of a city can have parts: "7.2" is one of "7". */
        fun isInAreaOf(city: Candidate) = city.area.isNotEmpty() && (area == city.area || area.startsWith("${city.area}."))
    }

    /**
     * The town that people would say when they are at this point. Null when there is none in the area.
     *
     * In the middle of Paris, the middle of a small town beside it can be nearer than that of Paris. So the distance counts as a part of the size of
     * the town. Well inside of a large city it is that one: "Shanghai", and not one of its districts. But only when both belong to the same area:
     * Brazzaville is beside Kinshasa, and still a city of its own.
     *
     * A large city must not reach over a border either: the airport of Hong Kong is not near to Shenzhen. The list does not know the borders. But it
     * has more places beside them, which only say their country. When one of another country is much nearer than all of this one, the point is there.
     */
    suspend fun nearest(point: GridPoint): Town? = withContext(Dispatchers.IO) {
        val near = mutableListOf<Candidate>()
        open().buffered().from(floor(point.latitude - AREA_DEGREES).toInt()).bufferedReader().useLines { lines ->
            for (line in lines) {
                // From south to north.
                val latitude = line.substring(0, line.indexOf('\t')).toDouble()
                if (latitude < point.latitude - AREA_DEGREES) continue
                if (latitude > point.latitude + AREA_DEGREES) break
                ensureActive()
                val column = line.split('\t', limit = 6)
                val distance = distanceKm(point, latitude, column[1].toDouble())
                if (distance <= AREA_KM) near += Candidate(line, distance, (column[2].toIntOrNull() ?: SMALLEST_REACH) / 10.0, column[3], column[4], isTown = column.size > 5)
            }
        }
        val towns = near.filter { it.isTown }
        if (towns.isEmpty()) return@withContext null
        val first = best(towns)
        val nearest = near.minBy { it.distanceKm }
        val isAbroad = nearest.distanceKm < near.filter { it.country == first.country }.minOf { it.distanceKm } * MUCH_NEARER
        val there = if (isAbroad) towns.filter { it.country == nearest.country } else emptyList()
        val town = if (there.isEmpty()) first else best(there)
        town.line.split('\t').let { Town(it[5], it.getOrNull(6)) }
    }

    /** By the size of the towns alone. */
    private fun best(near: List<Candidate>): Candidate {
        val town = near.minBy { it.share }
        return near.filter { it.share < WELL_INSIDE && it.reachKm > town.reachKm && town.isInAreaOf(it) }.maxByOrNull { it.reachKm } ?: town
    }

    /** Goes to where this degree of latitude begins, which the first line says. */
    private fun InputStream.from(degree: Int): InputStream {
        val index = ByteArrayOutputStream()
        while (true) {
            val byte = read()
            if (byte == -1 || byte == '\n'.code) break
            index.write(byte)
        }
        var left = index.toString().split('\t')[degree.coerceIn(-90, 90) + 90].toLong()
        while (left > 0) {
            val skipped = skip(left)
            if (skipped <= 0) break
            left -= skipped
        }
        return this
    }

    private fun distanceKm(point: GridPoint, latitude: Double, longitude: Double): Double {
        val north = sin(Math.toRadians(abs(latitude - point.latitude)) / 2).pow(2)
        val east = sin(Math.toRadians(longitude - point.longitude) / 2).pow(2)
        val part = north + cos(Math.toRadians(latitude)) * cos(Math.toRadians(point.latitude)) * east
        return EARTH_KM * asin(sqrt(part.coerceIn(0.0, 1.0)))
    }

    private companion object {
        const val EARTH_KM = 12_742.0

        /** Farther away, "near" would not be true any more. */
        const val AREA_KM = 50.0
        const val AREA_DEGREES = 0.46

        /** In tenths of a kilometer. */
        const val SMALLEST_REACH = 10
        const val WELL_INSIDE = 0.5

        /**
         * Checked with all 240,000 places of GeoNames, each without itself. Beside the borders, 529 get into the right country with this rule, and 49
         * out of it. With a larger number there would be more of both, and the old city of Jerusalem would have the name of a village.
         */
        const val MUCH_NEARER = 0.4
    }
}
