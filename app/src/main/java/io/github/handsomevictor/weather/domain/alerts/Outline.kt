package io.github.handsomevictor.weather.domain.alerts

import io.github.handsomevictor.weather.core.GridPoint
import kotlin.math.cos
import kotlin.math.hypot

/** A line on the map, in degrees: the whole border of an area, or a part of one. */
class Outline(private val latitudes: DoubleArray, private val longitudes: DoubleArray) {
    /**
     * A way from the point to the east crosses the line an odd number of times. When the line is a whole border, the point lies inside
     * of it.
     */
    fun isCrossedOddly(latitude: Double, longitude: Double): Boolean {
        var odd = false
        for (i in 1..latitudes.lastIndex) {
            val from = latitudes[i - 1]
            val to = latitudes[i]
            if ((from > latitude) == (to > latitude)) continue
            val crossing = longitudes[i - 1] + (longitudes[i] - longitudes[i - 1]) * (latitude - from) / (to - from)
            if (longitude < crossing) odd = !odd
        }
        return odd
    }

    fun isCrossedOddly(point: GridPoint): Boolean = isCrossedOddly(point.latitude, point.longitude)

    fun kilometresFrom(latitude: Double, longitude: Double): Double {
        // On so short a distance the Earth is flat. A degree of longitude gets shorter to the north.
        val shrink = cos(Math.toRadians(latitude))
        fun x(i: Int) = (longitudes[i] - longitude) * shrink
        fun y(i: Int) = latitudes[i] - latitude
        return (1..latitudes.lastIndex).minOf { i ->
            val dx = x(i) - x(i - 1)
            val dy = y(i) - y(i - 1)
            val length = dx * dx + dy * dy
            val along = if (length == 0.0) 0.0 else (-(x(i - 1) * dx + y(i - 1) * dy) / length).coerceIn(0.0, 1.0)
            hypot(x(i - 1) + along * dx, y(i - 1) + along * dy)
        } * KM_PER_DEGREE
    }

    fun kilometresFrom(point: GridPoint): Double = kilometresFrom(point.latitude, point.longitude)

    private companion object {
        const val KM_PER_DEGREE = 111.2
    }
}
