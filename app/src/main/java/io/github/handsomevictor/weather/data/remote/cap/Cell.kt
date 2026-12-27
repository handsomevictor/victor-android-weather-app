package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import kotlin.math.floor

/**
 * Half a degree of latitude and longitude. Requests to the alert server are only about whole cells, so it learns roughly where
 * somebody is, and never that a place was added or has moved a little.
 */
data class Cell(val south: Double, val west: Double) {
    val id: String get() = "$south,$west"

    /**
     * A little more than the cell. So an area is also found when it ends just outside, and the edges that [clippedTo] makes are far
     * away from every place in the cell.
     */
    val box: Box
        get() = Box(
            south = (south - MARGIN).coerceAtLeast(-90.0),
            west = (west - MARGIN).coerceAtLeast(-180.0),
            north = (south + SIZE + MARGIN).coerceAtMost(90.0),
            east = (west + SIZE + MARGIN).coerceAtMost(180.0),
        )

    companion object {
        private const val SIZE = 0.5
        private const val MARGIN = 0.05

        fun of(point: GridPoint) = Cell(floor(point.latitude / SIZE) * SIZE, floor(point.longitude / SIZE) * SIZE)
    }
}

data class Box(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * The part of the ring inside of the box, or null when there is none. For every point in the box the answer to "is it inside?" stays
 * the same. The border of a whole country becomes a few numbers this way.
 */
internal fun Ring.clippedTo(box: Box): Ring? {
    if (latitudes.max() < box.south || latitudes.min() > box.north) return null
    if (longitudes.max() < box.west || longitudes.min() > box.east) return null
    val whole = latitudes.zip(longitudes) { latitude, longitude -> doubleArrayOf(latitude, longitude) }
    val clipped = whole
        .cut(axis = 0, limit = box.south, keepsAbove = true)
        .cut(axis = 0, limit = box.north, keepsAbove = false)
        .cut(axis = 1, limit = box.west, keepsAbove = true)
        .cut(axis = 1, limit = box.east, keepsAbove = false)
        .ifEmpty { return null }
    val closed = if (clipped.first().contentEquals(clipped.last())) clipped else clipped + clipped.first()
    return Ring(closed.map { it[0] }, closed.map { it[1] })
}

/** Cuts off everything on one side of a straight line. */
private fun List<DoubleArray>.cut(axis: Int, limit: Double, keepsAbove: Boolean): List<DoubleArray> {
    fun inside(point: DoubleArray) = if (keepsAbove) point[axis] - limit else limit - point[axis]
    val result = mutableListOf<DoubleArray>()
    var before = lastOrNull() ?: return result
    for (point in this) {
        val from = inside(before)
        val to = inside(point)
        if ((from >= 0) != (to >= 0)) {
            val part = from / (from - to)
            // Exactly on the line, without the error of the calculation.
            result += DoubleArray(2) { if (it == axis) limit else before[it] + (point[it] - before[it]) * part }
        }
        if (to >= 0) result += point
        before = point
    }
    return result
}
