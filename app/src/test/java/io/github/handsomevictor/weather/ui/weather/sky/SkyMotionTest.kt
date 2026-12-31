package io.github.handsomevictor.weather.ui.weather.sky

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A sky that moves needs power, so it only moves while somebody can see it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w200dp-h300dp-mdpi")
class SkyMotionTest {
    @get:Rule
    val compose = createComposeRule()

    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
    private var isVisible = true
    private var isBusy = false
    private var reducesMotion by mutableStateOf(false)
    private val window = object : WindowInfo {
        override var isWindowFocused by mutableStateOf(true)
    }
    private var sky by mutableStateOf(Sky(1f, rain = 1f))

    private fun show() {
        // An animation without an end only runs when the test moves the clock.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AppTheme(dark = false) {
                CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalReduceMotion provides reducesMotion, LocalWindowInfo provides window) {
                    SkyBackground(sky, isVisible = { isVisible }, isBusy = { isBusy })
                }
            }
        }
        compose.mainClock.advanceTimeBy(100)
    }

    /** All colours on the screen. The rain is drawn without a shader, so this works everywhere. */
    private fun picture(): Int {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        return pixels.buffer.contentHashCode()
    }

    private fun brightness(): Float {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        return List(100) { pixels[pixels.width / 2, it * pixels.height / 100].luminance() }.average().toFloat()
    }

    private fun moves(): Boolean {
        val before = picture()
        compose.mainClock.advanceTimeBy(300)
        return picture() != before
    }

    @Test
    fun `it moves while it is on the screen`() {
        show()
        assertEquals(true, moves())
        isVisible = false
        compose.mainClock.advanceTimeBy(50)
        assertEquals("on another page", false, moves())
        isVisible = true
        compose.mainClock.advanceTimeBy(50)
        assertEquals(true, moves())
    }

    @Test
    fun `the rain goes on while the page scrolls, and everything slow waits`() {
        show()
        isBusy = true
        compose.mainClock.advanceTimeBy(50)
        assertEquals(true, moves())
        compose.runOnUiThread { sky = Sky(0f) }
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals("the stars", false, moves())
        isBusy = false
        compose.mainClock.advanceTimeBy(50)
        assertEquals("the stars", true, moves())
    }

    /** The user could not see that they move at all, when they needed four minutes for the page. */
    @Test
    fun `somebody who looks at the clouds for a moment sees that they move`() {
        for (wind in listOf(0f, 0.3f, 1f)) {
            assertTrue("wind $wind", 1 / cloudSpeed(wind) in 8f..40f)
            if (wind > 0) assertEquals("the other way", -cloudSpeed(wind), cloudSpeed(-wind), 0f)
        }
        sky = Sky(1f, clouds = 0.5f)
        show()
        assertEquals(true, moves())
    }

    /** Another wind only changes how fast they go on. Calculated from the time, they would all jump at once. */
    @Test
    fun `the clouds do not jump when a refresh brings another wind`() {
        val clock = SkyClock()
        val seconds = 1_000_000_000L
        fun wayIn(time: Long, wind: Float): Double {
            val before = clock.cloudWay
            clock.start(time)
            for (part in 1..30) clock.tick(time + part * seconds / 30, Sky(1f, clouds = 0.5f, wind = wind), isBusy = false)
            return clock.cloudWay - before
        }
        assertEquals(cloudSpeed(0f).toDouble(), wayIn(0, wind = 0f), 1e-3)
        assertEquals(cloudSpeed(1f).toDouble(), wayIn(3_600 * seconds, wind = 1f), 1e-3)
        assertEquals(cloudSpeed(-1f).toDouble(), wayIn(7_200 * seconds, wind = -1f), 1e-3)
    }

    @Test
    fun `it stands still while the app is not open`() {
        show()
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.mainClock.advanceTimeBy(50)
        assertEquals(false, moves())
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.advanceTimeBy(50)
        assertEquals(true, moves())
    }

    /** The app is still resumed then. */
    @Test
    fun `it stands still behind the notifications`() {
        show()
        for (isInFront in listOf(true, false, true)) {
            compose.runOnUiThread { window.isWindowFocused = isInFront }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(50)
            assertEquals(isInFront, moves())
        }
    }

    @Test
    fun `it stands still while the phone saves power`() {
        val power = ApplicationProvider.getApplicationContext<Context>().getSystemService(PowerManager::class.java)
        shadowOf(power).setIsPowerSaveMode(true)
        show()
        assertEquals(false, moves())
    }

    @Test
    fun `it stops when the phone begins to save power, and goes on after that`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        show()
        assertEquals(true, moves())
        for (saves in listOf(true, false)) {
            shadowOf(context.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(saves)
            context.sendBroadcast(Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(50)
            assertEquals(!saves, moves())
        }
    }

    @Test
    fun `it is not left half way when animations are removed during a change`() {
        sky = Sky(1f)
        reducesMotion = true
        show()
        val day = brightness()
        compose.runOnUiThread { sky = Sky(0f) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        val night = brightness()
        // The same again, but slowly, and interrupted.
        compose.runOnUiThread { reducesMotion = false }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        compose.runOnUiThread { sky = Sky(1f) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(150)
        val between = brightness()
        assertTrue("$night $between $day", between in night + 0.02f..day - 0.02f)
        compose.runOnUiThread { reducesMotion = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        assertEquals(day, brightness(), 0.02f)
    }

    @Test
    fun `it stands still without animations, and changes at once`() {
        reducesMotion = true
        show()
        assertEquals(false, moves())
        val rain = picture()
        compose.runOnUiThread { sky = Sky(1f) }
        compose.waitForIdle()
        // A few frames until it is composed and drawn. The way from one sky to the other takes much longer.
        compose.mainClock.advanceTimeBy(64)
        val dry = picture()
        assertNotEquals(rain, dry)
        assertEquals("the new sky is there at once", false, moves())
    }
}
