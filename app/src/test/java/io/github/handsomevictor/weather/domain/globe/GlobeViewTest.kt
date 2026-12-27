package io.github.handsomevictor.weather.domain.globe

import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class GlobeViewTest {
    private fun view(camera: GlobeCamera) = GlobeView(camera, centerX = 540.0, centerY = 900.0, wholeRadius = 480.0)

    private val cameras = arbitrary { rs ->
        fun between(from: Double, to: Double) = from + rs.random.nextDouble() * (to - from)
        GlobeCamera(between(-90.0, 90.0), between(-180.0, 180.0), between(-180.0, 180.0), between(1.0, 8.0))
    }

    /** Only where a finger can always hold a place: not near a pole. */
    private val calmCameras = arbitrary { rs ->
        cameras.sample(rs).value.let { it.copy(latitude = it.latitude * 0.6) }
    }

    /** Positions on the globe, up to [furthest] of its radius from the middle. */
    private fun Arb.Companion.positions(furthest: Double) = arbitrary { rs ->
        val distance = sqrt(rs.random.nextDouble()) * furthest
        val angle = rs.random.nextDouble() * 2 * PI
        distance * cos(angle) to distance * sin(angle)
    }

    private fun GlobeView.at(position: Pair<Double, Double>) = centerX + position.first * radius to centerY + position.second * radius

    private fun assertSamePlace(expected: GeoPoint, actual: GeoPoint?, tolerance: Double = 1e-6) {
        assertNotNull(actual)
        val aside = wrapped(expected.longitude - actual!!.longitude) * cos(Math.toRadians(expected.latitude))
        val apart = hypot(expected.latitude - actual.latitude, aside)
        assertTrue(apart < tolerance, "$expected, but was $actual")
    }

    @Tag("core")
    @Test
    fun `there and back gives the same point, also when the globe is turned and zoomed`() = runBlocking<Unit> {
        checkAll(cameras, Arb.positions(furthest = 0.999)) { camera, position ->
            val view = view(camera)
            val (x, y) = view.at(position)
            val place = view.placeAt(x, y)!!
            val back = view.positionOf(place)
            assertEquals(x, back.x, 1e-4)
            assertEquals(y, back.y, 1e-4)
            assertTrue(back.height > 0)
            assertTrue(place.latitude in -90.0..90.0 && place.longitude in -180.0..180.0, place.toString())
        }
    }

    @Test
    fun `places are where a globe has them`() {
        // The globe from above 0 N 0 E: the North Pole is at the top, India on the right.
        val view = view(GlobeCamera(0.0, 0.0))
        assertSamePlace(GeoPoint(0.0, 0.0), view.placeAt(540.0, 900.0))
        assertEquals(900.0 - 480, view.positionOf(GeoPoint(90.0, 0.0)).y, 1e-9)
        assertEquals(540.0 + 480, view.positionOf(GeoPoint(0.0, 90.0)).x, 1e-9)
        assertSamePlace(GeoPoint(30.0, 0.0), view.placeAt(540.0, 900.0 - 480 * 0.5))
        assertSamePlace(GeoPoint(0.0, 30.0), view.placeAt(540.0 + 480 * 0.5, 900.0))

        // The Eiffel Tower, seen from above Longyearbyen and from above Rio de Janeiro, calculated by hand.
        val paris = GeoPoint(48.8584, 2.2945)
        val fromTheNorth = view(GlobeCamera(78.22, 15.65)).positionOf(paris)
        assertEquals(540.0 - 480 * cos(Math.toRadians(48.8584)) * sin(Math.toRadians(13.3555)), fromTheNorth.x, 1e-6)
        assertTrue(fromTheNorth.y > 900 && fromTheNorth.height > 0)
        val fromRio = view(GlobeCamera(-22.9519, -43.2105)).positionOf(paris)
        assertTrue(fromRio.x > 540 && fromRio.y < 900 && fromRio.height > 0)
    }

    @Test
    fun `heading turns the picture clockwise`() {
        val view = view(GlobeCamera(0.0, 0.0, heading = 90.0))
        val pole = view.positionOf(GeoPoint(90.0, 0.0))
        assertEquals(540.0 + 480, pole.x, 1e-9)
        assertEquals(900.0, pole.y, 1e-9)
    }

    @Test
    fun `the other side is behind, and next to the globe there is no place`() {
        val view = view(GlobeCamera(48.86, 2.29))
        assertEquals(-1.0, view.positionOf(GeoPoint(-48.86, -177.71)).height, 1e-9)
        assertNull(view.placeAt(540.0 + 481, 900.0))
        assertNull(view.placeAt(540.0 + 340, 900.0 + 340))
    }

    @Test
    fun `both sides of 180 degrees and both poles are found`() {
        val dateLine = view(GlobeCamera(0.0, 180.0))
        assertEquals(179.0, dateLine.placeAt(540.0 - 480 * sin(Math.toRadians(1.0)), 900.0)!!.longitude, 1e-9)
        assertEquals(-179.0, dateLine.placeAt(540.0 + 480 * sin(Math.toRadians(1.0)), 900.0)!!.longitude, 1e-9)
        assertEquals(90.0, view(GlobeCamera(90.0, 0.0)).placeAt(540.0, 900.0)!!.latitude, 1e-6)
        assertEquals(-90.0, view(GlobeCamera(-90.0, 77.0)).placeAt(540.0, 900.0)!!.latitude, 1e-6)
    }

    @Tag("core")
    @Test
    fun `on a large globe the place under the finger stays under it, and north stays where it is`() = runBlocking<Unit> {
        var held = 0
        checkAll(calmCameras, Arb.positions(furthest = 0.45), Arb.positions(furthest = 0.45)) { calm, from, to ->
            val camera = calm.copy(zoom = max(calm.zoom, 3.0))
            val view = view(camera)
            val (fromX, fromY) = view.at(from)
            val (toX, toY) = view.at(to)
            val place = view.placeAt(fromX, fromY)!!
            val moved = view.dragged(fromX, fromY, toX, toY)
            assertEquals(camera.heading, moved.heading)
            // With north up, a place never gets further to the side than its circle of latitude is wide. And the view ends at the poles.
            if (abs(place.latitude) < 60 && abs(moved.latitude) < 90) {
                assertSamePlace(place, view(moved).placeAt(toX, toY))
                held++
            }
        }
        assertTrue(held > 20, "Only $held drags were checked")
    }

    @Test
    fun `it stays under the finger during a long drag in many small steps`() {
        // Zoomed in, as someone does who looks for a place.
        var camera = GlobeCamera(48.86, 2.29, heading = 12.0, zoom = 5.0)
        val place = view(camera).placeAt(700.0, 800.0)!!
        var x = 700.0
        var y = 800.0
        repeat(80) {
            camera = view(camera).dragged(x, y, x - 4.5, y + 2.5)
            x -= 4.5
            y += 2.5
        }
        assertSamePlace(place, view(camera).placeAt(x, y))
    }

    /** The camera after a finger has gone from [fromX] to [toX] in steps of 8 pixels, at the height of the middle. */
    private fun swiped(start: GlobeCamera, fromX: Int, toX: Int) = (fromX..toX step 8).zipWithNext()
        .fold(start) { camera, (x, next) -> view(camera).dragged(x.toDouble(), 900.0, next.toDouble(), 900.0) }

    @Test
    fun `a swipe to the side over the whole globe turns it around its axis`() {
        val paris = GlobeCamera(48.86, 2.29)
        for ((from, to) in listOf(80 to 1000, 540 to 1000, 300 to 900)) {
            // Many times, as someone does who wants to see the other side.
            var camera = paris
            repeat(5) { camera = swiped(camera, from, to) }
            assertEquals(paris.latitude, camera.latitude, 0.5, "$from $to")
        }
        val once = (paris.longitude - swiped(paris, 80, 1000).longitude).mod(360.0)
        assertTrue(once in 120.0..240.0, "$once degrees")
    }

    @Test
    fun `the place always goes as far to the side as the finger`() = runBlocking<Unit> {
        checkAll(calmCameras, Arb.positions(furthest = 0.5), Arb.numericDouble(-0.05, 0.05)) { calm, from, aside ->
            val view = view(calm.copy(latitude = calm.latitude / 2, heading = 0.0))
            val (x, y) = view.at(from)
            val place = view.placeAt(x, y)!!
            val toX = x + aside * view.radius
            val reached = view(view.dragged(x, y, toX, y)).positionOf(place)
            assertEquals(toX, reached.x, 1e-3)
            // It leaves the finger upwards or downwards by a part of the way only.
            assertTrue(abs(reached.y - y) <= abs(toX - x) + 1e-6, "${reached.y - y} for ${toX - x}")
        }
    }

    @Test
    fun `at the pole the view ends, and the globe still turns to the sides`() {
        val view = view(GlobeCamera(85.0, 10.0))
        val moved = view.dragged(540.0, 1100.0, 640.0, 1300.0)
        assertEquals(90.0, moved.latitude, 1e-9)
        assertTrue(abs(wrapped(moved.longitude - 10)) > 5, moved.toString())
    }

    @Test
    fun `nowhere does a small step of the finger make the globe jump`() = runBlocking<Unit> {
        // Also next to the globe, at its edge and exactly on a pole.
        checkAll(cameras, Arb.positions(furthest = 1.3), Arb.numericDouble(0.0, 2 * PI)) { camera, from, direction ->
            val view = view(camera)
            val (x, y) = view.at(from)
            val moved = view.dragged(x, y, x + 3 * cos(direction), y + 3 * sin(direction))
            val degrees = Math.toDegrees(3 / view.radius)
            assertTrue(abs(moved.latitude - camera.latitude) <= 6.01 * degrees, "$camera $moved")
            assertTrue(abs(wrapped(moved.longitude - camera.longitude)) <= 6.01 * degrees, "$camera $moved")
        }
        val pole = view(GlobeCamera(50.0, 20.0)).positionOf(GeoPoint(90.0, 0.0))
        val moved = view(GlobeCamera(50.0, 20.0)).dragged(pole.x, pole.y, pole.x + 5, pole.y)
        assertTrue(abs(moved.longitude - 20) < 4, moved.toString())
    }

    @Tag("core")
    @Test
    fun `two fingers zoom and turn around the place between them`() = runBlocking<Unit> {
        val scales = Arb.numericDouble(0.7, 1.4)
        val twists = Arb.numericDouble(-30.0, 30.0)
        checkAll(calmCameras, Arb.positions(furthest = 0.35), scales, twists) { camera, at, scale, twist ->
            val view = view(camera.copy(latitude = camera.latitude / 2))
            val (x, y) = view.at(at)
            val place = view.placeAt(x, y)!!
            val after = view.pinched(x, y, x + 20, y - 10, scale, twist)
            assertEquals(camera.zoom * scale, after.zoom, 1e-9)
            assertEquals(0.0, wrapped(camera.heading + twist - after.heading), 1e-9)
            assertSamePlace(place, view(after).placeAt(x + 20, y - 10))
        }
    }

    @Test
    fun `two fingers that turn clockwise turn the globe clockwise`() {
        val view = view(GlobeCamera(10.0, 20.0))
        val right = GeoPoint(10.0, 40.0)
        val after = view(view.pinched(540.0, 900.0, 540.0, 900.0, scale = 1.0, twist = 90.0)).positionOf(right)
        assertTrue(after.y > 1000 && abs(after.x - 540) < 30, after.toString())
    }

    @Test
    fun `the way to another view goes the shorter way around`() {
        val fiji = GlobeCamera(-17.0, 178.0)
        val samoa = GlobeCamera(-13.0, -172.0, heading = -20.0, zoom = 3.0)
        val half = fiji.towards(samoa, 0.5)
        assertEquals(-177.0, half.longitude, 1e-9)
        assertEquals(-15.0, half.latitude, 1e-9)
        assertEquals(-10.0, half.heading, 1e-9)
        // Every part of the way makes the globe larger by the same factor.
        assertEquals(sqrt(3.0), half.zoom, 1e-9)
        val end = fiji.towards(samoa, 1.0)
        assertSamePlace(samoa.center, end.center)
        assertEquals(3.0, end.zoom, 1e-9)
    }
}
