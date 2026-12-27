package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class GlobeMotionTest {
    private val middle = Offset(500f, 600f)
    private val frames = Frames()

    private fun motion(camera: GlobeCamera = GlobeCamera(20.0, 10.0), frames: Frames = this.frames) =
        GlobeMotion(camera, frames.scope, spring(), now = { frames.time }).apply { window = GlobeWindow(500.0, 600.0, 400.0) }

    private fun assertNear(expected: GeoPoint, actual: GeoPoint?, tolerance: Double = 0.01) {
        assertEquals(expected.latitude, actual!!.latitude, tolerance)
        assertEquals(expected.longitude, actual.longitude, tolerance)
    }

    @Test
    fun `the place under the finger moves with it and stays where the finger stops`() {
        val motion = motion(GlobeCamera(20.0, 10.0, zoom = 4.0))
        var finger = Offset(450f, 500f)
        val place = motion.placeAt(finger)!!
        repeat(12) {
            val next = finger + Offset(12f, 9f)
            motion.drag(finger, next)
            finger = next
            assertNear(place, motion.placeAt(finger))
        }
        assertTrue(motion.isMoving)
        assertEquals(20.0, motion.rested.latitude)
        motion.release(finger, Velocity.Zero)
        assertFalse(motion.isMoving)
        assertNear(place, motion.placeAt(finger))
        assertEquals(motion.camera, motion.rested)
    }

    @Test
    fun `after a quick movement the globe goes on and gets slower and slower`() {
        val motion = motion()
        motion.release(middle, Velocity(2_000f, 0f))
        val way = mutableListOf(motion.camera.longitude)
        val count = frames.drawWhile { motion.isMoving.also { way += motion.camera.longitude } }
        val steps = way.zipWithNext { a, b -> a - b }.filter { it != 0.0 }
        // The finger moved 32 pixels in every frame, and the radius has 400. At 20 degrees north that is a turn of 4.9 degrees.
        assertEquals(4.9, steps.first(), 0.2)
        assertTrue(steps.zipWithNext().all { (a, b) -> b < a }, "$steps")
        assertTrue(steps.last() < 0.01, "it does not stop with a jerk: ${steps.last()}")
        assertTrue(count * Frames.MILLIS in 2_000..6_000, "$count frames")
        assertEquals(motion.camera, motion.rested)
    }

    @Test
    fun `a touch stops the globe at once`() {
        val motion = motion()
        motion.release(middle, Velocity(2_000f, 500f))
        repeat(5) { frames.draw() }
        assertTrue(motion.stop())
        val stopped = motion.camera
        repeat(5) { frames.draw() }
        assertEquals(stopped, motion.camera)
        assertFalse(motion.stop(), "it does not move any more")
        motion.release(middle, Velocity.Zero)
        assertEquals(stopped, motion.rested)
    }

    /** Somebody who taps on a globe that looks still means a place. */
    @Test
    fun `the last bit of a movement does not swallow a tap`() {
        for (zoom in listOf(1.0, 4.0)) for (speed in listOf(500f, 2_000f, 8_000f)) {
            val motion = motion(GlobeCamera(20.0, 10.0, zoom = zoom))
            motion.release(middle, Velocity(speed, 0f))
            var last = middle
            // Until it moves by less than a pixel in a tenth of a second.
            do {
                val before = motion.placeAt(middle)!!
                repeat((100 / Frames.MILLIS).toInt()) { frames.draw() }
                val view = motion.view!!
                last = view.positionOf(before).let { Offset(it.x.toFloat(), it.y.toFloat()) }
            } while ((last - middle).getDistance() > 1f)
            assertTrue(motion.isMoving, "it still goes on a little")
            assertFalse(motion.stop(), "zoom $zoom, speed $speed")
        }
    }

    @Test
    fun `outside of the limits the globe follows the fingers less and goes back`() {
        val motion = motion()
        motion.pinch(middle, middle, scale = 0.5f, twist = 0f)
        assertTrue(motion.camera.zoom in 0.7..0.95, "${motion.camera.zoom}")
        // The same way back, without a dead part in between.
        motion.pinch(middle, middle, scale = 2f, twist = 0f)
        assertEquals(1.0, motion.camera.zoom, 1e-6)

        motion.pinch(middle, middle, scale = 0.5f, twist = 0f)
        motion.release(middle, Velocity.Zero)
        frames.drawWhile { motion.isMoving }
        assertEquals(1.0, motion.rested.zoom)

        motion.pinch(middle, middle, scale = 20f, twist = 0f)
        assertTrue(motion.camera.zoom in 8.0..12.0, "${motion.camera.zoom}")
        motion.release(middle, Velocity.Zero)
        frames.drawWhile { motion.isMoving }
        assertEquals(8.0, motion.rested.zoom)
    }

    @Test
    fun `the place between two fingers stays there while they zoom and turn`() {
        val motion = motion()
        val from = Offset(420f, 520f)
        val place = motion.placeAt(from)!!
        val to = from + Offset(30f, 25f)
        motion.pinch(from, to, scale = 1.5f, twist = 25f)
        assertNear(place, motion.placeAt(to))
        assertEquals(1.5, motion.camera.zoom, 1e-6)
        assertEquals(25.0, motion.camera.heading, 1e-6)
    }

    @Test
    fun `a small tilt goes away and a clear one stays`() {
        for ((twist, end) in listOf(8f to 0.0, 40f to 40.0)) {
            val motion = motion()
            motion.pinch(middle, middle, scale = 1.4f, twist)
            motion.release(middle, Velocity.Zero)
            frames.drawWhile { motion.isMoving }
            assertEquals(end, motion.rested.heading, 1e-5)
            assertEquals(1.4, motion.rested.zoom, 1e-5)
        }
    }

    @Test
    fun `a double tap makes the place larger and not another one`() {
        val motion = motion()
        val finger = Offset(600f, 450f)
        val place = motion.placeAt(finger)!!
        for (zoom in listOf(2.0, 4.0, 8.0)) {
            motion.zoomIn(finger)
            frames.drawWhile { motion.isMoving.also { assertNear(place, motion.placeAt(finger), tolerance = 0.02) } }
            assertEquals(zoom, motion.rested.zoom, 1e-3)
        }
        // There is nothing larger. Then the whole globe comes back.
        motion.zoomIn(finger)
        frames.drawWhile { motion.isMoving }
        assertEquals(1.0, motion.rested.zoom)
    }

    @Test
    fun `it takes the shorter way over 180 degrees`() {
        val motion = motion(GlobeCamera(-17.0, 170.0))
        motion.moveTo(GlobeCamera(-10.0, -170.0))
        frames.drawWhile { motion.isMoving.also { assertTrue(abs(motion.camera.longitude) > 169, "${motion.camera}") } }
        assertEquals(GlobeCamera(-10.0, -170.0), motion.rested)
    }

    @Test
    fun `with removed animations only the inertia of the finger stays`() {
        val still = Frames(speed = 0f)
        val motion = motion(frames = still)
        val target = GlobeCamera(-30.0, 100.0, zoom = 4.0)
        motion.moveTo(target)
        still.draw()
        assertEquals(target, motion.rested)
        motion.zoomBy(0.5)
        still.draw()
        assertEquals(2.0, motion.rested.zoom, 1e-6)
        motion.release(middle, Velocity(2_000f, 0f))
        assertTrue(still.drawWhile { motion.isMoving } > 60)
    }

    @Test
    fun `without a finger the steps are smaller on a larger globe`() {
        val still = Frames(speed = 0f)
        val motion = motion(GlobeCamera(0.0, 170.0), still)
        motion.look(east = 1, north = 0)
        still.draw()
        assertEquals(-160.0, motion.rested.longitude, 1e-6)
        motion.zoomBy(2.0)
        still.draw()
        motion.look(east = 0, north = -1)
        still.draw()
        assertEquals(-15.0, motion.rested.latitude, 1e-6)
        repeat(9) { motion.look(east = 0, north = -1); still.draw() }
        assertEquals(-90.0, motion.rested.latitude)
    }

    /** The first layout comes after the first composition. */
    @Test
    fun `before the page has a size, nothing happens`() {
        val motion = motion().apply { window = null }
        motion.drag(middle, middle + Offset(9f, 9f))
        motion.pinch(middle, middle, 2f, 0f)
        motion.zoomIn(middle)
        motion.release(middle, Velocity(900f, 0f))
        assertFalse(motion.isMoving)
        assertEquals(GlobeCamera(20.0, 10.0), motion.rested)
        assertEquals(null, motion.placeAt(middle))
    }
}
