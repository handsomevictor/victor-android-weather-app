package io.github.handsomevictor.weather.ui.globe

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w500dp-h600dp-mdpi")
class GlobeGesturesTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var motion: GlobeMotion
    private val events = mutableListOf<String>()
    private val middle = Offset(250f, 300f)

    private val taps = object : GlobeTaps {
        override fun onTouched(at: Offset) = record("touched", at)
        override fun onTouchedByMistake() = record("by mistake")
        override fun onChosen(at: Offset) = record("chosen", at)
        private fun record(name: String, at: Offset? = null) {
            events += if (at == null) name else "$name ${at.x.toInt()} ${at.y.toInt()}"
        }
    }

    @Before
    fun showGlobe() = compose.setContent {
        val scope = rememberCoroutineScope()
        val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
        motion = remember {
            GlobeMotion(GlobeCamera(20.0, 10.0), scope, spring, now = { compose.mainClock.currentTime * 1_000_000 })
                .apply { window = GlobeWindow(250.0, 300.0, 200.0) }
        }
        Spacer(Modifier.fillMaxSize().testTag("globe").pointerInput(motion) { detectGlobeGestures(motion, taps) })
    }

    private fun touch(gesture: TouchInjectionScope.() -> Unit) = compose.onNodeWithTag("globe").performTouchInput(gesture)

    private fun TouchInjectionScope.tap(at: Offset) {
        down(at)
        advanceEventTime(40)
        up()
    }

    /** The whole globe can be seen, so it turns to the side without tilting. The place is then a little above or below the finger. */
    private fun assertNear(expected: GeoPoint?, actual: GeoPoint?) {
        assertEquals(expected!!.latitude, actual!!.latitude, 2.0)
        assertEquals(expected.longitude, actual.longitude, 1.0)
    }

    @Test
    fun `a tap marks the place at once and chooses it when no second tap comes`() {
        compose.mainClock.autoAdvance = false
        touch { tap(middle) }
        assertEquals(listOf("touched 250 300"), events)
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf("touched 250 300", "chosen 250 300"), events)
        assertEquals(GlobeCamera(20.0, 10.0), motion.camera)
    }

    @Test
    fun `a double tap zooms in and chooses nothing`() {
        val finger = Offset(300f, 250f)
        val place = motionAfterStart().placeAt(finger)
        touch { tap(finger - Offset(3f, 3f)); advanceEventTime(100); tap(finger) }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        assertEquals(listOf("touched 297 247", "by mistake"), events)
        assertEquals(2.0, motion.camera.zoom, 0.01)
        assertNear(place, motion.placeAt(finger))
    }

    @Test
    fun `two taps at different places choose both`() {
        touch { tap(middle); advanceEventTime(100); tap(Offset(100f, 300f)) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1.0, motion.camera.zoom, 0.0)
        assertEquals("chosen 100 300", events.last())
    }

    private fun motionAfterStart(): GlobeMotion {
        compose.waitForIdle()
        return motion
    }

    @Test
    fun `the globe follows one finger and goes on when it leaves`() {
        motionAfterStart()
        val finger = Offset(200f, 300f)
        // The first movement only decides that it is one.
        touch { down(finger); moveTo(finger + Offset(30f, 0f)) }
        val place = motion.placeAt(finger + Offset(30f, 0f))
        assertEquals(GlobeCamera(20.0, 10.0), motion.camera)
        compose.mainClock.autoAdvance = false
        touch { repeat(6) { moveBy(Offset(12f, 2f)) } }
        assertNear(place, motion.placeAt(finger + Offset(102f, 12f)))
        val left = motion.camera
        touch { up() }
        assertTrue(motion.isMoving)
        compose.mainClock.advanceTimeBy(100)
        assertTrue("${left.longitude} ${motion.camera.longitude}", motion.camera.longitude < left.longitude - 5)

        // The next touch catches the globe. That is no tap.
        touch { down(middle) }
        val caught = motion.camera
        compose.mainClock.advanceTimeBy(100)
        assertEquals(caught, motion.camera)
        touch { up() }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(caught, motion.camera)
        assertFalse(motion.isMoving)
        assertEquals(emptyList<String>(), events)
    }

    /** That happens on a computer that is very busy. */
    @Test
    fun `a movement of which only the ends are known turns the globe and is no tap`() {
        motionAfterStart()
        val (from, to) = Offset(300f, 300f) to Offset(200f, 300f)
        val place = motion.placeAt(from)
        compose.mainClock.autoAdvance = false
        touch { down(from); advanceEventTime(100); updatePointerTo(0, to); up() }
        assertNear(place, motion.placeAt(to))
        val left = motion.camera
        compose.mainClock.advanceTimeBy(100)
        assertTrue(motion.camera.longitude > left.longitude + 5)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a finger that rests before it leaves throws nothing`() {
        motionAfterStart()
        touch {
            down(middle)
            repeat(8) { moveBy(Offset(-12f, 0f)) }
            advanceEventTime(300)
            moveBy(Offset(-0.5f, 0f))
            advanceEventTime(300)
        }
        val before = motion.camera
        touch { up() }
        compose.waitForIdle()
        assertEquals(before, motion.camera)
    }

    @Test
    fun `two fingers make the globe larger, and the place between them stays`() {
        motionAfterStart()
        val place = motion.placeAt(middle)
        touch {
            down(0, middle - Offset(40f, 0f))
            down(1, middle + Offset(40f, 0f))
            repeat(8) {
                updatePointerBy(0, Offset(-10f, 0f))
                updatePointerBy(1, Offset(10f, 0f))
                move()
            }
        }
        assertEquals(3.0, motion.camera.zoom, 0.01)
        assertNear(place, motion.placeAt(middle))
        val before = motion.camera
        // They do not leave at the same time, and the second one moves a little.
        touch { up(0); updatePointerBy(1, Offset(9f, 4f)); move(); up(1) }
        compose.waitForIdle()
        assertEquals(before.zoom, motion.camera.zoom, 0.01)
        assertEquals(before.longitude, motion.camera.longitude, 3.0)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `fingers that zoom do not tilt the globe, and those that turn do`() {
        motionAfterStart()
        touch {
            down(0, middle - Offset(80f, 0f))
            down(1, middle + Offset(80f, 0f))
            // 5 degrees.
            updatePointerTo(1, middle + Offset(80f, 14f))
            move()
        }
        assertEquals(0.0, motion.camera.heading, 0.0)
        touch {
            // To 90 degrees.
            for (step in listOf(Offset(70f, 40f), Offset(40f, 70f), Offset(0f, 80f))) {
                updatePointerTo(1, middle + step)
                updatePointerTo(0, middle - step)
                move()
            }
        }
        assertEquals(85.0, motion.camera.heading, 5.0)
        touch { up(0); up(1) }
        compose.waitForIdle()
        assertTrue("${motion.camera.heading}", motion.camera.heading > 60)
    }

    @Test
    fun `a long press is no tap`() {
        touch { down(middle); advanceEventTime(900); up() }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), events)
        assertFalse(motion.isMoving)
    }
}
