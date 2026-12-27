package io.github.handsomevictor.weather.ui.navigation

import android.app.Activity
import android.os.Looper
import android.os.OutcomeReceiver
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.absoluteValue

/** The way out of the app. What Android draws behind it can only be seen on a phone, so here is something else instead of the home screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class SlideOutOfAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakeHome(private val works: Boolean = true, private val canLeave: Boolean = true) : Behind {
        var hasLeft = false

        /** So many frames it takes until something is there: the home screen, or only the wallpaper when the app asks for that. */
        var busy = 0
        var busyWithWallpaper = 0
        var hasOnlyWallpaper = false
        override var isShown by mutableStateOf(false)
        override fun show(): Boolean {
            isShown = works
            return works
        }

        override fun isThere() = (if (hasOnlyWallpaper) busyWithWallpaper-- else busy--) <= 0

        override fun showOnlyWallpaper(): Boolean {
            hasOnlyWallpaper = true
            return true
        }

        override fun hide() {
            isShown = false
        }

        override fun leave(): Boolean {
            hasLeft = canLeave
            return canLeave
        }
    }

    private var isFirstPage by mutableStateOf(true)
    private var taps = 0
    private val dispatcher get() = compose.activity.onBackPressedDispatcher

    private var shownHome by mutableStateOf<Behind?>(null)
    private var homeColor by mutableStateOf(Color.Transparent)

    /** The first call opens the app, the next ones only change its [home]. */
    private fun show(home: Behind, color: Color = Color.Transparent) {
        val isNew = shownHome == null
        shownHome = home
        homeColor = color
        compose.mainClock.autoAdvance = true
        if (isNew) {
            compose.setContent {
                AppTheme(dark = false) {
                    Box(Modifier.background(homeColor)) {
                        key(shownHome) {
                            SlideOutOfApp(isFirstPage, shownHome) { Box(Modifier.fillMaxSize().background(Color.White).testTag("app").clickable { taps++ }) }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun left() = compose.onNodeWithTag("app").fetchSemanticsNode().positionInRoot.x
    private fun frames(count: Int) = repeat(count) { compose.mainClock.advanceTimeByFrame() }

    private fun swipe(edge: Int, vararg way: Int) = way.forEachIndexed { index, x ->
        compose.runOnUiThread {
            val event = BackEventCompat(x.toFloat(), 300f, index / 100f, edge)
            if (index == 0) dispatcher.dispatchOnBackStarted(event)
            dispatcher.dispatchOnBackProgressed(event)
        }
        frames(8)
    }

    @Test
    fun `the app follows the finger to the right and leaves`() {
        val home = FakeHome()
        show(home)
        swipe(BackEventCompat.EDGE_LEFT, 10, 110, 210)
        assertTrue(home.isShown)
        assertEquals(200f, left(), 1f)
        compose.runOnUiThread { dispatcher.onBackPressed() }
        frames(5)
        assertTrue("${left()}", left() > 250)
        assertFalse("It leaves before it is out", home.hasLeft)
        frames(40)
        assertTrue(home.hasLeft)
        assertFalse("The next start would be slow", compose.activity.isFinishing)
    }

    @Test
    fun `from the right edge it goes to the left, and comes back when the finger does`() {
        val home = FakeHome()
        show(home)
        swipe(BackEventCompat.EDGE_RIGHT, 390, 290, 190)
        assertEquals(-200f, left(), 1f)
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        frames(3)
        assertTrue("It jumps: ${left()}", left() in -200f..-50f)
        assertTrue(home.isShown)
        frames(40)
        assertEquals(0f, left(), 0f)
        assertFalse("The window is still transparent", home.isShown)
        assertFalse(home.hasLeft)
    }

    @Test
    fun `a button of Android does the same`() {
        val home = FakeHome()
        show(home)
        compose.runOnUiThread { dispatcher.onBackPressed() }
        frames(8)
        assertTrue("${left()}", left() > 50)
        assertFalse(home.hasLeft)
        frames(40)
        assertTrue(home.hasLeft)
    }

    private fun finger(x: Float) = BackEventCompat(x, 300f, x / 400, BackEventCompat.EDGE_LEFT)
    private val waysOut = listOf(
        { dispatcher.onBackPressed() },
        {
            dispatcher.dispatchOnBackStarted(finger(10f))
            dispatcher.dispatchOnBackProgressed(finger(10f))
            dispatcher.dispatchOnBackProgressed(finger(310f))
        },
    )

    /** @return after how many milliseconds the app moves. */
    private fun waits(home: FakeHome, leave: () -> Unit, longest: Long = 1_000): Long {
        show(home)
        val start = compose.mainClock.currentTime
        compose.runOnUiThread(leave)
        while (left() == 0f) {
            frames(1)
            assertTrue("It never moves", compose.mainClock.currentTime - start < longest)
        }
        assertTrue(home.isShown)
        val millis = compose.mainClock.currentTime - start
        // The finger lets go, for the next one.
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        return millis
    }

    /** Android needs a moment to draw it. Until then there is only black, and the app must not uncover that. */
    @Test
    fun `the app waits until the home screen is there`() {
        for (leave in waysOut) {
            val home = FakeHome()
            val moved = waits(home, leave)
            assertTrue("$moved ms", moved in 50..120)
            assertFalse(home.hasOnlyWallpaper)
        }
    }

    /** Then the home screen needs longer too. But nobody may think that the app does not react. */
    @Test
    fun `on a phone that is busy the app waits longer, but not for ever`() {
        for (leave in waysOut) {
            val slow = FakeHome().apply { busy = 8 }
            waits(slow, leave).let { assertTrue("$it ms", it in 180..260) }
            assertFalse(slow.hasOnlyWallpaper)
            val tooSlow = FakeHome().apply { busy = Int.MAX_VALUE; busyWithWallpaper = 5 }
            waits(tooSlow, leave).let { assertTrue("$it ms", it in 630..730) }
            assertTrue(tooSlow.hasOnlyWallpaper)
        }
    }

    /** Android shows nothing new for up to 5 s after it has started the home screen again. Leaving before that would make the window smaller. */
    @Test
    fun `when Android has started the home screen again, the app still slides out`() {
        for (leave in waysOut) {
            val home = FakeHome().apply { busy = Int.MAX_VALUE; busyWithWallpaper = 4_500 / 16 }
            waits(home, leave, longest = 5_400).let { assertTrue("$it ms", it in 5_000..5_250) }
            assertFalse(home.hasLeft)
        }
    }

    /** Then there is only black behind the app, and only Android knows when that is over. */
    @Test
    fun `when nothing is there, the app leaves without moving`() {
        for (leave in waysOut) {
            val home = FakeHome().apply { busy = Int.MAX_VALUE; busyWithWallpaper = Int.MAX_VALUE }
            show(home)
            compose.runOnUiThread(leave)
            compose.runOnUiThread { dispatcher.onBackPressed() }
            var frames = 0
            while (!home.hasLeft) {
                frames(1)
                assertEquals(0f, left(), 0f)
                assertTrue("It never leaves", ++frames < 5_900 / 16)
            }
            assertTrue("$frames frames", frames > 5_500 / 16)
        }
    }

    /** The home screen is red here. Something in the colour of the app instead would be a bright flash. */
    @Test
    fun `only the home screen is behind the app, and nothing is left of the app when it is out`() {
        for (edge in listOf(BackEventCompat.EDGE_LEFT, BackEventCompat.EDGE_RIGHT)) {
            show(FakeHome(), Color.Red)
            fun reds() = compose.onRoot().captureToImage().toPixelMap().let { pixels -> List(400) { pixels[it, 700] }.map { it.red > 0.8f && it.green < 0.1f && it.blue < 0.1f } }
            assertEquals(0, reds().count { it })
            compose.runOnUiThread { dispatcher.dispatchOnBackStarted(BackEventCompat(200f, 300f, 0f, edge)) }
            compose.runOnUiThread { dispatcher.onBackPressed() }
            var before = 0
            repeat(30) {
                frames(1)
                val reds = reds()
                val uncovered = left().absoluteValue.toInt()
                // The line at the edge of the app is one pixel, and the app can stand between two pixels.
                assertTrue("$uncovered pixels, ${reds.count { it }} are red", reds.count { it } >= uncovered - 2)
                assertTrue(uncovered >= before)
                before = uncovered
            }
            assertEquals(400, before)
            assertEquals("The line stays", 400, reds().count { it })
        }
    }

    @Test
    fun `when the window cannot be transparent, nothing moves and Android closes the app`() {
        show(FakeHome(works = false))
        swipe(BackEventCompat.EDGE_LEFT, 10, 110, 210)
        assertEquals(0f, left(), 0f)
        compose.runOnUiThread { dispatcher.onBackPressed() }
        frames(4)
        assertEquals(0f, left(), 0f)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun `when the app cannot go behind the others, Android closes it`() {
        show(FakeHome(canLeave = false))
        compose.runOnUiThread { dispatcher.onBackPressed() }
        frames(40)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun `an app that was not closed is there again`() {
        val home = FakeHome()
        show(home)
        compose.runOnUiThread { dispatcher.onBackPressed() }
        // A busy phone can need more than one second to close it. Until then the app must not come back.
        frames(120)
        assertEquals(400f, left(), 0f)
        frames(120)
        assertEquals(0f, left(), 0f)
        assertFalse(home.isShown)
    }

    @Test
    fun `an app that has stopped in the middle is whole when it comes back`() {
        val home = FakeHome()
        show(home)
        swipe(BackEventCompat.EDGE_LEFT, 10, 110, 210)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(home.isShown)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        frames(3)
        assertEquals(0f, left(), 0f)
    }

    @Test
    fun `nobody can tap on an app that leaves`() {
        show(FakeHome())
        compose.runOnUiThread { dispatcher.onBackPressed() }
        frames(6)
        compose.onRoot().performTouchInput { down(centerRight); up() }
        frames(2)
        assertEquals(0, taps)
    }

    /** What Android 17 does with a home screen that it has started again in the background: it takes it for visible, so it does not show it. */
    class ActivityBeforeLostHome : Activity() {
        private var isTakenForVisible = true
        var isHomeVisible = false

        override fun setTranslucent(translucent: Boolean): Boolean {
            if (!translucent) isHomeVisible = false else if (!isTakenForVisible) isHomeVisible = true
            isTakenForVisible = translucent
            return true
        }

        override fun requestFullscreenMode(request: Int, approvalCallback: OutcomeReceiver<Void?, Throwable>?) = Unit
    }

    @Test
    fun `a home screen that Android has started again gets visible, too`() {
        val activity = Robolectric.buildActivity(ActivityBeforeLostHome::class.java).setup().get()
        val home = HomeScreen(activity, canBeLost = true)
        assertTrue(home.show())
        assertTrue(home.isShown)
        assertTrue("There is only black behind the app", activity.isHomeVisible)
        home.hide()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        assertFalse(home.isShown)
        assertFalse(activity.isHomeVisible)
    }

    @Test
    fun `on other pages it does nothing`() {
        isFirstPage = false
        show(FakeHome())
        swipe(BackEventCompat.EDGE_LEFT, 10, 110, 210)
        assertEquals(0f, left(), 0f)
    }
}
