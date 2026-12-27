package io.github.handsomevictor.weather.domain.globe

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The globe after the finger has left: it goes on with the speed of the finger and gets slower and slower. The camera follows from the
 * time since then and not from the frame before, so a late frame does not change the movement.
 */
class GlobeFling private constructor(
    private val start: GlobeCamera,
    private val latitude: Glide,
    private val longitude: Glide,
) {
    /** @param latitudeSpeed in degrees per second, like [longitudeSpeed]. */
    constructor(start: GlobeCamera, latitudeSpeed: Double, longitudeSpeed: Double) : this(
        start,
        // The view ends at a pole. The globe does not hit it, it slows down earlier. To the sides it goes on.
        Glide(latitudeSpeed, room = 90 - if (latitudeSpeed > 0) start.latitude else -start.latitude),
        Glide(longitudeSpeed, room = Double.POSITIVE_INFINITY),
    )

    fun at(seconds: Double): GlobeCamera = start.copy(
        latitude = (start.latitude + latitude.distance(seconds)).coerceIn(-90.0, 90.0),
        longitude = wrapped(start.longitude + longitude.distance(seconds)),
    )

    /** When less than [degrees] are left, which nobody can see. */
    fun secondsUntilStill(degrees: Double): Double = max(latitude.secondsUntil(degrees), longitude.secondsUntil(degrees))

    private class Glide(private val speed: Double, room: Double) {
        /** In this time the speed drops to 37 %. All that is left to go is speed * time. */
        private val time = if (speed == 0.0) SLOWDOWN else min(SLOWDOWN, max(room, 0.0) / abs(speed))

        fun distance(seconds: Double) = if (time == 0.0) 0.0 else speed * time * (1 - exp(-seconds / time))

        fun secondsUntil(rest: Double): Double {
            val all = abs(speed) * time
            return if (all <= rest) 0.0 else time * ln(all / rest)
        }
    }

    companion object {
        /** Seconds. Longer than a list, because a globe is heavy, and a quick swipe should reach the other side of the Earth. */
        private const val SLOWDOWN = 0.55
        private const val FASTEST = 420.0
        private const val STEP = 0.001

        /**
         * The fling for a finger that leaves at [x], [y] with this speed in pixels per second. The globe goes on with the same speed, so
         * nobody sees when the finger has left.
         */
        fun from(view: GlobeView, x: Double, y: Double, speedX: Double, speedY: Double): GlobeFling {
            val next = view.thrown(x, y, x + speedX * STEP, y + speedY * STEP)
            val latitude = (next.latitude - view.camera.latitude) / STEP
            val longitude = wrapped(next.longitude - view.camera.longitude) / STEP
            val limit = min(1.0, FASTEST / max(hypot(latitude, longitude), 1e-9))
            return GlobeFling(view.camera, latitude * limit, longitude * limit)
        }
    }
}
