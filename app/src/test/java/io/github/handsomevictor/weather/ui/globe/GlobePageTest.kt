package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.spring
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class GlobePageTest {
    @get:Rule
    val compose = createComposeRule()

    private val forecast = parseGlobeManifest(testJson, fixture("globe/manifest.json"))
    private val now = Instant.parse("2026-12-23T12:20:00Z")
    private val home = GlobeCamera(48.86, 2.29)
    private val frames = Frames()

    private fun page(): GlobePage {
        val motion = GlobeMotion(home, frames.scope, spring(), now = { frames.time }).apply { window = GlobeWindow(500.0, 600.0, 400.0) }
        return GlobePage(motion, GlobeTime(frames.scope, spring()), GlobeLayer.Temperature, home).also { it.show(forecast, now) }
    }

    private fun rest() = repeat(200) { frames.draw() }

    @Test
    fun `it asks for the picture of now until the user has chosen a time`() {
        val page = page()
        assertEquals(GlobeLook(GlobeLayer.Temperature, time = null), page.look())
        assertEquals(4, page.now)
        page.time.goTo(6)
        rest()
        assertEquals(GlobeLook(GlobeLayer.Temperature, Instant.parse("2026-12-23T18:00:00Z")), page.look())
        page.time.drag(9.4)
        page.time.settle()
        assertEquals(GlobeLook(GlobeLayer.Temperature, Instant.parse("2026-12-24T03:00:00Z")), page.look())
    }

    @Test
    fun `the globe follows the phone until the user turns it`() {
        val page = page()
        page.moveHome(GlobeCamera(52.52, 13.41))
        rest()
        assertEquals(13.41, page.motion.rested.longitude, 1e-6)
        assertFalse(page.isAway)
        page.motion.moveTo(GlobeCamera(0.0, 100.0))
        rest()
        assertTrue(page.isAway)
        page.moveHome(home)
        rest()
        assertEquals(100.0, page.motion.rested.longitude, 1e-6)
        page.goHome()
        rest()
        assertEquals(home, page.motion.rested)
        assertFalse(page.isAway)
    }

    @Test
    fun `a place that a sheet covers moves above it`() {
        val page = page()
        val place = page.motion.view!!.placeAt(500.0, 900.0)!!
        page.keepAbove(place, y = 650.0)
        rest()
        val position = page.motion.view!!.positionOf(place)
        assertEquals(650.0, position.y, 2.0)
        assertEquals(500.0, position.x, 2.0)
        // In landscape there is little room above the sheet.
        page.keepAbove(place, y = 210.0)
        rest()
        assertEquals("as high as it can be seen well", 600 - 0.85 * 400, page.motion.view!!.positionOf(place).y, 2.0)
        // One that can be seen stays where it is.
        val before = page.motion.camera
        page.keepAbove(page.motion.view!!.placeAt(500.0, 400.0)!!, y = 650.0)
        rest()
        assertEquals(before, page.motion.camera)
        page.keepAbove(GeoPoint(-before.latitude, before.longitude + 180), y = 650.0)
        rest()
        assertEquals("behind the globe", before, page.motion.camera)
    }

    @Test
    fun `a globe that is on its way up only turns when that is not enough`() {
        val page = page()
        val place = page.motion.view!!.placeAt(500.0, 900.0)!!
        val before = page.motion.camera
        val higher = page.motion.window!!.let { it.copy(centerY = it.centerY - 200) }
        page.keepAbove(place, y = 720.0, higher)
        rest()
        assertEquals(before, page.motion.camera)
        page.keepAbove(place, y = 650.0, higher)
        rest()
        page.motion.window = higher
        assertEquals(650.0, page.motion.view!!.positionOf(place).y, 2.0)
    }

    @Test
    fun `everything stays when the user comes back to the page`() {
        val tester = StateRestorationTester(compose)
        lateinit var page: GlobePage
        tester.setContent { page = rememberGlobePage(home) }
        compose.runOnIdle {
            page.motion.window = GlobeWindow(500.0, 600.0, 400.0)
            page.layer = GlobeLayer.Precipitation
            page.show(forecast, now)
            page.time.goTo(9)
            page.motion.jumpTo(GlobeCamera(10.0, 20.0, heading = 30.0, zoom = 4.0))
        }
        compose.waitForIdle()
        val before = page
        tester.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertTrue(before !== page)
            page.show(forecast, now)
            assertEquals(GlobeCamera(10.0, 20.0, heading = 30.0, zoom = 4.0), page.motion.camera)
            assertEquals(GlobeLook(GlobeLayer.Precipitation, Instant.parse("2026-12-24T03:00:00Z"), isClose = true), page.look())
            assertEquals(9, page.time.step)
        }
    }

    /** Hours later, "now" is another picture, and the phone can be somewhere else. */
    @Test
    fun `what the user has not chosen is not kept`() {
        val tester = StateRestorationTester(compose)
        lateinit var page: GlobePage
        var place = home
        tester.setContent { page = rememberGlobePage(place) }
        compose.runOnIdle { page.show(forecast, now) }
        place = GlobeCamera(52.52, 13.41)
        tester.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            page.show(forecast, Instant.parse("2026-12-23T18:10:00Z"))
            assertEquals(6, page.time.step)
            assertEquals(place, page.motion.camera)
        }
    }

    /** The card then writes the time of the picture. It must not say that it is the weather of now. */
    @Test
    fun `another picture than that of now is shown with its own time`() {
        val page = page()
        assertNull(page.shown)
        assertFalse(page.isInstead)
        page.show(forecast, now, index = 2)
        assertTrue(page.isInstead)
        assertEquals(2, page.time.step)
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), page.shown)
        assertEquals(GlobeLook(GlobeLayer.Temperature, time = null, instead = Instant.parse("2026-12-23T06:00:00Z")), page.look())
        // The right one has come.
        page.show(forecast, now, index = 4)
        assertFalse(page.isInstead)
        assertNull(page.shown)
        assertEquals(4, page.time.step)
    }
}
