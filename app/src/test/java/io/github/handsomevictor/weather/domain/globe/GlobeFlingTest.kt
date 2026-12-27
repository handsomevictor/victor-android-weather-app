package io.github.handsomevictor.weather.domain.globe

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.math.abs

class GlobeFlingTest {
    private val camera = GlobeCamera(20.0, 170.0)
    private val frame = 1 / 60.0
    private fun degreesPerFrame(fling: GlobeFling, value: (GlobeCamera) -> Double) =
        (0..240).map { value(fling.at(it * frame)) }.zipWithNext { a, b -> wrapped(b - a) }

    @Tag("core")
    @Test
    fun `it goes on with the speed of the finger and gets slower in every frame`() {
        val steps = degreesPerFrame(GlobeFling(camera, 0.0, 120.0)) { it.longitude }
        assertEquals(120 * frame, steps.first(), 0.05)
        steps.zipWithNext { a, b -> assertTrue(b < a) }
        assertTrue(steps.last() < 0.01)
    }

    @Test
    fun `it goes over 180 degrees`() {
        val end = GlobeFling(camera, 0.0, 120.0).at(5.0)
        assertEquals(-180 + 170 + 120 * 0.55 - 180, end.longitude, 0.1)
    }

    @Test
    fun `it slows down before the pole and still turns`() {
        val fling = GlobeFling(GlobeCamera(60.0, 0.0), 300.0, 100.0)
        val steps = degreesPerFrame(fling) { it.latitude }
        assertEquals(300 * frame, steps.first(), 0.5)
        // No hard stop: each step is smaller than the one before, until the pole is reached.
        steps.zipWithNext { a, b -> assertTrue(b <= a) }
        assertEquals(90.0, fling.at(3.0).latitude, 1e-3)
        assertEquals(55.0, fling.at(5.0).longitude, 0.1)
        assertEquals(GlobeCamera(90.0, 0.0), GlobeFling(GlobeCamera(90.0, 0.0), 50.0, 0.0).at(1.0))
    }

    @Test
    fun `the globe has the speed of the finger, also when it is zoomed in`() {
        for (zoom in listOf(1.0, 6.0)) {
            val view = GlobeView(GlobeCamera(48.86, 2.29, zoom = zoom), 540.0, 900.0, 480.0)
            val place = view.placeAt(600.0, 850.0)!!
            val fling = GlobeFling.from(view, 600.0, 850.0, 900.0, -400.0)
            val next = GlobeView(fling.at(0.01), 540.0, 900.0, 480.0).positionOf(place)
            assertEquals(9.0, next.x - 600, 0.3)
            // When the whole globe can be seen, it does not tilt any more to hold the place exactly.
            assertEquals(-4.0, next.y - 850, if (zoom == 1.0) 2.0 else 0.3)
        }
    }

    @Test
    fun `a quick swipe to the side does not go to the pole`() {
        val view = GlobeView(GlobeCamera(48.86, 2.29), 540.0, 900.0, 480.0)
        for (x in listOf(200.0, 400.0, 540.0, 900.0)) {
            val end = GlobeFling.from(view, x, 870.0, -2_700.0, 0.0).at(5.0)
            assertEquals(48.86, end.latitude, 0.5, "from $x")
            assertTrue(abs(wrapped(end.longitude - 2.29)) > 45, end.toString())
        }
    }

    @Test
    fun `it is never faster than a little more than one turn in a second`() {
        val view = GlobeView(GlobeCamera(0.0, 0.0), 540.0, 900.0, 480.0)
        val step = GlobeFling.from(view, 540.0, 900.0, 30_000.0, 0.0).at(0.001).longitude
        assertTrue(abs(step) <= 0.421 && abs(step) > 0.4, step.toString())
    }

    @Test
    fun `it ends when nobody can see it move any more`() {
        val fling = GlobeFling(camera, 10.0, 120.0)
        val end = fling.secondsUntilStill(0.05)
        assertEquals(0.05, abs(wrapped(fling.at(end).longitude - fling.at(60.0).longitude)), 1e-6)
        assertEquals(0.0, GlobeFling(camera, 0.0, 0.0).secondsUntilStill(0.05))
    }
}
