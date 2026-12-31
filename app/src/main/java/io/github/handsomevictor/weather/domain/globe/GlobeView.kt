package io.github.handsomevictor.weather.domain.globe

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A place on the globe in degrees. It is exact, so it must become a GridPoint before it leaves the phone. */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * How the globe is turned: the place in the middle of the view, and how far north is turned clockwise from "up". In degrees.
 *
 * These three numbers and not a free rotation, because the globe then keeps north up while a finger moves it. With a free rotation it
 * would be tilted after a few turns, and nobody finds their country on it any more.
 */
data class GlobeCamera(val latitude: Double, val longitude: Double, val heading: Double = 0.0, val zoom: Double = 1.0) {
    val center: GeoPoint get() = GeoPoint(latitude, longitude)

    /** Part of the way to [target], the shorter way around. From 1x to 2x takes as long as from 4x to 8x. */
    fun towards(target: GlobeCamera, part: Double) = GlobeCamera(
        (latitude + (target.latitude - latitude) * part).coerceIn(-90.0, 90.0),
        wrapped(longitude + wrapped(target.longitude - longitude) * part),
        wrapped(heading + wrapped(target.heading - heading) * part),
        zoom * (target.zoom / zoom).pow(part),
    )
}

/** A position on the screen in pixels. [height] is how near it is, from 1 in the middle to 0 at the edge. Negative is behind the globe. */
data class ScreenPoint(val x: Double, val y: Double, val height: Double)

/**
 * The globe on the screen, seen from very far away. Everything is in pixels, with y downwards, like on a canvas.
 *
 * GlobeShader does the same calculation as [placeAt] for every pixel, with [right], [up] and [front] as its only input. GlobeShaderTest
 * compares the two.
 *
 * @param wholeRadius of the globe at zoom 1.
 */
class GlobeView(val camera: GlobeCamera, val centerX: Double, val centerY: Double, private val wholeRadius: Double) {
    val radius = wholeRadius * camera.zoom

    private val latitude = Math.toRadians(camera.latitude)
    private val longitude = Math.toRadians(camera.longitude)
    private val heading = Math.toRadians(camera.heading)

    /** Points to the middle of the view, from the middle of the Earth. x is 0 N 0 E, y is 0 N 90 E, z is the North Pole. */
    val front = Direction(cos(latitude) * cos(longitude), cos(latitude) * sin(longitude), sin(latitude))
    private val east = Direction(-sin(longitude), cos(longitude), 0.0)
    private val north = Direction(-sin(latitude) * cos(longitude), -sin(latitude) * sin(longitude), cos(latitude))
    val right = east * cos(heading) + north * sin(heading)
    val up = north * cos(heading) + east * -sin(heading)

    /** The place under a position on the screen. Null next to the globe. */
    fun placeAt(x: Double, y: Double): GeoPoint? {
        val aside = (x - centerX) / radius
        val above = (centerY - y) / radius
        val rest = 1 - aside * aside - above * above
        if (rest < 0) return null
        val place = right * aside + up * above + front * sqrt(rest)
        return GeoPoint(Math.toDegrees(atan2(place.z, hypot(place.x, place.y))), Math.toDegrees(atan2(place.y, place.x)))
    }

    fun positionOf(place: GeoPoint): ScreenPoint = positionOf(place.direction())

    fun positionOf(direction: Direction) =
        ScreenPoint(centerX + radius * (direction dot right), centerY - radius * (direction dot up), direction dot front)

    /**
     * The camera after a finger has moved from one position to another, with north always up:
     * - While the whole globe can be seen, it is like a globe on a desk. A finger that moves to the side turns it around its axis, and the
     *   place under it goes along its circle of latitude. To hold the place exactly, the globe would have to tilt, and some swipes to the
     *   side over Paris would end at the North Pole.
     * - The larger it is, the more it tilts. From [HOLDS] times on, the place stays exactly under the finger.
     * - At the edge, a place would have to move very quickly to follow. There the globe turns as if it were touched in its middle.
     */
    fun dragged(fromX: Double, fromY: Double, toX: Double, toY: Double): GlobeCamera =
        moved(fromX, fromY, toX, toY, tilting = ((camera.zoom - 1) / (HOLDS - 1)).coerceIn(0.0, 1.0), holding = 0.6..0.9)

    /**
     * The same for a globe that goes on without a finger: a movement to the side only turns it around its axis. When it tilted at the end
     * of the drag, it would go on tilting, up to the pole.
     */
    fun thrown(fromX: Double, fromY: Double, toX: Double, toY: Double): GlobeCamera =
        moved(fromX, fromY, toX, toY, tilting = 0.0, holding = 0.6..0.9)

    /**
     * @param tilting how much the globe tilts for a movement to the side, from 0 to 1.
     * @param holding where it stops to follow the finger, in radii from its middle.
     */
    private fun moved(
        fromX: Double, fromY: Double, toX: Double, toY: Double, tilting: Double, holding: ClosedFloatingPointRange<Double>,
    ): GlobeCamera {
        val from = northUp(fromX, fromY)
        val to = northUp(toX, toY)
        val furthest = max(from.length, to.length)
        // As in the middle of the view, but not faster than at 60 degrees. A pole would need an endless speed.
        val plain = Flat((from.x - to.x) / max(cos(latitude), 0.5), from.y - to.y)
        val turn = if (furthest < 1) held(from, to, tilting) else plain
        val share = part(furthest, holding)
        return camera.copy(
            latitude = Math.toDegrees(latitude + plain.y + (turn.y - plain.y) * share).coerceIn(-90.0, 90.0),
            longitude = wrapped(Math.toDegrees(longitude + plain.x + (turn.x - plain.x) * share)),
        )
    }

    /** From 1 at the start of the range to 0 at its end. */
    private fun part(value: Double, range: ClosedFloatingPointRange<Double>) =
        ((range.endInclusive - value) / (range.endInclusive - range.start)).coerceIn(0.0, 1.0)

    /**
     * The camera after two fingers have moved: the globe is [scale] times as large and turned clockwise by [twist] degrees, and the
     * place that was in the middle between the fingers is there again.
     */
    fun pinched(fromX: Double, fromY: Double, toX: Double, toY: Double, scale: Double, twist: Double): GlobeCamera {
        val turned = GlobeView(
            camera.copy(zoom = camera.zoom * scale, heading = wrapped(camera.heading + twist)), centerX, centerY, wholeRadius,
        )
        val aside = (fromX - centerX) * scale
        val below = (fromY - centerY) * scale
        val angle = Math.toRadians(twist)
        val turnedX = centerX + aside * cos(angle) - below * sin(angle)
        val turnedY = centerY + aside * sin(angle) + below * cos(angle)
        // Nobody zooms to go to the side. So the place is held everywhere on the globe.
        return turned.moved(turnedX, turnedY, toX, toY, tilting = 1.0, holding = 0.9..1.0)
    }

    /**
     * How far the camera must turn and tilt, in radians, so that what is at [from] comes to [to]. Both are on the globe. A pole has no
     * way to the side when north stays up, so close to it the speed is limited. For [tilting] see [moved].
     */
    private fun held(from: Flat, to: Flat, tilting: Double): Flat {
        val limit = FASTEST * Flat(to.x - from.x, to.y - from.y).length
        val rise = sqrt(1 - from.x * from.x - from.y * from.y)
        // The place under the finger, seen from the middle of the Earth: along the axis, and towards the longitude of the camera.
        val axis = from.y * cos(latitude) + rise * sin(latitude)
        val towards = rise * cos(latitude) - from.y * sin(latitude)
        // Its circle of latitude has this radius. The place can only be moved to the side along this circle.
        val circle = hypot(from.x, towards)
        val before = atan2(from.x, towards)
        val sine = asin((to.x / max(circle, 1e-9)).coerceIn(-1.0, 1.0))
        val after = if (towards >= 0) sine else PI - sine
        val turn = radians(before - after).coerceIn(-limit, limit)
        // Now it is at the right distance to the side. Tilt the globe until the height is right, too.
        fun tilt(towards: Double): Double {
            val slope = asin((to.y / max(hypot(axis, towards), 1e-9)).coerceIn(-1.0, 1.0))
            return radians(atan2(axis, towards) - slope - latitude).coerceIn(-limit, limit)
        }
        val withoutTurn = tilt(towards)
        return Flat(turn, withoutTurn + (tilt(circle * cos(before - turn)) - withoutTurn) * tilting)
    }

    /** A position from the middle of the globe, in radii, with north above. */
    private fun northUp(x: Double, y: Double): Flat {
        val aside = (x - centerX) / radius
        val above = (centerY - y) / radius
        return Flat(aside * cos(heading) - above * sin(heading), aside * sin(heading) + above * cos(heading))
    }

    private class Flat(val x: Double, val y: Double) {
        val length get() = hypot(x, y)
    }

    private companion object {
        /** How much faster than in the middle of the view the globe can turn. At 80 degrees north 5.8 is needed to hold a place. */
        const val FASTEST = 6.0

        /** The zoom from which on a finger holds the place under it exactly. */
        const val HOLDS = 3.0
    }
}

/** An arrow with three parts, see [GlobeView.front]. */
class Direction(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: Direction) = Direction(x + other.x, y + other.y, z + other.z)
    operator fun times(factor: Double) = Direction(x * factor, y * factor, z * factor)
    infix fun dot(other: Direction) = x * other.x + y * other.y + z * other.z
}

/** From the middle of the Earth to this place, see [GlobeView.front]. */
fun GeoPoint.direction(): Direction {
    val (north, east) = Math.toRadians(latitude) to Math.toRadians(longitude)
    return Direction(cos(north) * cos(east), cos(north) * sin(east), sin(north))
}

/** The same angle between -180 and 180 degrees. */
internal fun wrapped(degrees: Double): Double = (degrees + 180).mod(360.0) - 180

private fun radians(angle: Double): Double = (angle + PI).mod(2 * PI) - PI
