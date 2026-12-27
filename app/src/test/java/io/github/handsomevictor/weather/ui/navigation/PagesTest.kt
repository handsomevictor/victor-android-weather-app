package io.github.handsomevictor.weather.ui.navigation

import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.sign

private const val WIDTH = 400

/** Where the pages are while they move, in pixels. The screen is 400 pixels wide. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-mdpi")
abstract class PageMoves(scale: Float?) {
    private val motion = scale?.let { object : MotionDurationScale { override val scaleFactor = it } } ?: EmptyCoroutineContext

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>(ComposeUiTestConfig(motion))

    protected val navigation = NavigationState(mutableStateOf(Tab.Weather), Tab.entries.associateWith { NavBackStack(it.route) })
    protected val states = mutableMapOf<String, Lifecycle>()
    protected var hasKeyboard = true
    private val keyboard = object : SoftwareKeyboardController {
        override fun show() = Unit
        override fun hide() {
            hasKeyboard = false
        }
    }
    private val dispatcher get() = compose.activity.onBackPressedDispatcher
    private val backEdge = BackEdge()

    /** The places are open on top of the weather. */
    protected fun show(direction: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction, LocalSoftwareKeyboardController provides keyboard, LocalBackEdge provides backEdge) {
                AppTheme(dark = false) {
                    val entries = navigation.entries { route ->
                        NavEntry(route) {
                            states[route.toString()] = LocalLifecycleOwner.current.lifecycle
                            Box(Modifier.fillMaxSize().testTag(route.toString()))
                        }
                    }
                    Pages(entries, navigation::step, navigation::back)
                }
            }
        }
        compose.runOnIdle { navigation.open(PlacesRoute) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    protected fun isThere(page: Any) = compose.onAllNodes(hasTestTag(page.toString())).fetchSemanticsNodes().isNotEmpty()

    /** The left edge of a page. Checks that no page is ever smaller than the screen. */
    protected fun left(page: Any): Float {
        val coordinates = compose.onNodeWithTag(page.toString()).fetchSemanticsNode().layoutInfo.coordinates
        val root = generateSequence(coordinates) { it.parentLayoutCoordinates }.last()
        val start = root.localPositionOf(coordinates, Offset.Zero)
        val end = root.localPositionOf(coordinates, Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
        val screen = compose.onRoot().fetchSemanticsNode().layoutInfo.coordinates.boundsInRoot()
        assertEquals("$page is not as wide as the screen", screen.width, end.x - start.x, 0.01f)
        assertEquals("$page is not as high as the screen", screen.height, end.y - start.y, 0.01f)
        return start.x
    }

    /** With a stopped clock nobody tells Compose about a change. */
    protected fun change(what: () -> Unit) = compose.runOnUiThread {
        what()
        Snapshot.sendApplyNotifications()
    }

    protected fun frames(count: Int = 1) = repeat(count) { compose.mainClock.advanceTimeByFrame() }

    private var x = 0f
    private var edge = BackEventCompat.EDGE_LEFT

    /** Android says a smoothed progress that is behind the finger. Only the place of the finger counts. */
    private fun event() = BackEventCompat(x, 300f, abs(x - if (edge == BackEventCompat.EDGE_LEFT) 0 else WIDTH) / WIDTH * 0.8f, edge)

    protected fun touch(from: Int) {
        edge = from
        x = if (from == BackEventCompat.EDGE_LEFT) 10f else WIDTH - 10f
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(event())
            dispatcher.dispatchOnBackProgressed(event())
        }
        frames(3)
    }

    /** The finger moves on by [step] pixels in every frame. */
    protected fun drag(step: Int, count: Int) = repeat(count) {
        x += step
        compose.runOnUiThread { dispatcher.dispatchOnBackProgressed(event()) }
        frames()
    }

    protected fun release() = compose.runOnUiThread { dispatcher.onBackPressed() }
    protected fun cancel() = compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
    protected fun pressBack() = release()

    /** What the app gets of a gesture on Android 13, before Android takes the touch away from it. */
    protected fun touchOnAndroid13(x: Int, end: Int = MotionEvent.ACTION_CANCEL) {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, end)) {
            val event = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), action, x.toFloat(), 300f, 0)
            backEdge.onTouch(event, WIDTH)
            event.recycle()
        }
    }

    protected fun settle() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    protected fun assertAlone(page: Any) {
        assertEquals(0f, left(page), 0f)
        listOf(WeatherRoute, PlacesRoute, SettingsRoute).filter { it != page }.forEach { assertFalse("$it is still there", isThere(it)) }
        assertEquals(Lifecycle.State.RESUMED, states.getValue(page.toString()).currentState)
    }
}

class PagesTest : PageMoves(scale = null) {
    @Test
    fun `the page is where the finger is, over the whole width`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        for (target in listOf(100, 200, 300, 380)) {
            drag(step = 10, count = (target - left(PlacesRoute).toInt()) / 10)
            frames(6)
            // The finger began 10 pixels from the edge.
            assertEquals(target.toFloat(), left(PlacesRoute), 10f)
        }
        assertTrue("the page below is not moving with it", left(WeatherRoute) in -10f..0f)
    }

    @Test
    fun `from the right edge it goes to the left`() {
        show()
        touch(from = BackEventCompat.EDGE_RIGHT)
        drag(step = -10, count = 20)
        frames(6)
        assertEquals(-200f, left(PlacesRoute), 1f)
        // Half of a quarter of the screen, from the other side.
        assertEquals(50f, left(WeatherRoute), 1f)
        release()
        frames(8)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) < -300)
        settle()
        assertAlone(WeatherRoute)
    }

    @Test
    fun `the page is only a little behind a moving finger`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        val behind = 200 - left(PlacesRoute)
        assertTrue("$behind pixels behind the finger, which moves 10 pixels per frame", behind in 0f..25f)
    }

    @Test
    fun `a page that is let go keeps its speed`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 15)
        release()
        val way = List(12) { left(PlacesRoute).also { frames() } }.zipWithNext { a, b -> b - a }
        assertTrue("It stops for a moment: $way", way.take(8).all { it >= 8 })
        assertTrue("It jumps: $way", way.all { it <= 40 })
        settle()
        assertAlone(WeatherRoute)
    }

    @Test
    fun `a cancelled gesture glides back`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        cancel()
        val way = List(30) { left(PlacesRoute).also { frames() } }
        val start = way.indexOf(way.max())
        assertTrue("It does not glide: $way", way.drop(start).zipWithNext().all { (a, b) -> b <= a && a - b < 60 })
        assertTrue("It swings to the other side: $way", way.all { it >= 0 })
        settle()
        assertAlone(PlacesRoute)
    }

    @Test
    fun `the arrow and the buttons of Android push the page out to the right`() {
        show()
        pressBack()
        frames(6)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) > 50)
        assertTrue("${left(WeatherRoute)}", left(WeatherRoute) < 0)
        assertFalse("The keyboard waits until the page is out", hasKeyboard)
        settle()
        assertAlone(WeatherRoute)
    }

    /** @return where the page goes, as a side. */
    private fun sideAfter(touch: () -> Unit): Float {
        touch()
        pressBack()
        frames(6)
        val side = sign(left(PlacesRoute))
        assertTrue("${left(PlacesRoute)}", abs(left(PlacesRoute)) > 50)
        assertTrue("${left(WeatherRoute)}", left(WeatherRoute) * side < 0)
        settle()
        assertAlone(WeatherRoute)
        change { navigation.open(PlacesRoute) }
        settle()
        return side
    }

    @Test
    fun `on Android 13 the page goes to the side of the finger as well`() {
        show()
        assertEquals(-1f, sideAfter { touchOnAndroid13(390) })
        assertEquals(1f, sideAfter { touchOnAndroid13(10) })
        assertEquals("A finger that is gone before Android takes the touch away", -1f, sideAfter { touchOnAndroid13(390, end = MotionEvent.ACTION_UP) })
    }

    /** Then somebody presses a button. Nobody tells the app that a gesture was given up, so only the time can say it. */
    @Test
    fun `on Android 13 a touch that is over does not decide where the page goes`() {
        show()
        assertEquals("A tap", 1f, sideAfter { touchOnAndroid13(300, end = MotionEvent.ACTION_UP) })
        assertEquals("A tap at the edge", 1f, sideAfter { touchOnAndroid13(390, end = MotionEvent.ACTION_UP); SystemClock.sleep(500) })
        assertEquals("A gesture that was given up", 1f, sideAfter { touchOnAndroid13(390); SystemClock.sleep(3_000) })
    }

    @Test
    fun `a new page comes from the right`() {
        show()
        change { navigation.back() }
        settle()
        hasKeyboard = true
        change { navigation.open(PlacesRoute) }
        frames(6)
        assertTrue("A new page may have a keyboard", hasKeyboard)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) in 50f..390f)
        assertTrue("${left(WeatherRoute)}", left(WeatherRoute) < 0)
        assertEquals(Lifecycle.State.STARTED, states.getValue(PlacesRoute.toString()).currentState)
        settle()
        assertAlone(PlacesRoute)
    }

    @Test
    fun `where one reads from right to left, it is the other way round`() {
        show(LayoutDirection.Rtl)
        pressBack()
        frames(6)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) < -50)
        settle()
        change { navigation.open(PlacesRoute) }
        frames(6)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) < -50)
        settle()
        // The finger still decides.
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        assertTrue("${left(PlacesRoute)}", left(PlacesRoute) > 100)
    }

    @Test
    fun `nothing slides between two tabs`() {
        show()
        for (tab in listOf(Tab.Settings, Tab.Weather)) {
            val last = navigation.selectedTab
            change { navigation.select(tab) }
            frames(4)
            val pages = listOf(if (tab == Tab.Weather) PlacesRoute else tab.route, if (last == Tab.Weather) PlacesRoute else last.route)
            pages.forEach { assertEquals(0f, left(it), 0f) }
            settle()
        }
        assertAlone(PlacesRoute)
    }

    @Test
    fun `back from another tab slides to the weather`() {
        show()
        change { navigation.back(); navigation.select(Tab.Settings) }
        settle()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        assertTrue("${left(SettingsRoute)}", left(SettingsRoute) > 100)
        release()
        settle()
        assertEquals(Tab.Weather, navigation.selectedTab)
        assertAlone(WeatherRoute)
    }

    @Test
    fun `a page can be caught while it still comes in`() {
        show()
        change { navigation.back() }
        settle()
        change { navigation.open(PlacesRoute) }
        frames(4)
        val caught = left(PlacesRoute)
        assertTrue("$caught", caught in 100f..399f)
        touch(from = BackEventCompat.EDGE_LEFT)
        assertTrue("It jumps from $caught to ${left(PlacesRoute)}", abs(left(PlacesRoute) - caught) < 120)
        release()
        settle()
        assertAlone(WeatherRoute)
    }

    @Test
    fun `a page that is opened while another one leaves lies on top`() {
        show()
        change { navigation.back() }
        frames(4)
        change { navigation.select(Tab.Settings) }
        frames(2)
        assertTrue(isThere(PlacesRoute) && isThere(SettingsRoute))
        settle()
        assertAlone(SettingsRoute)
    }
}

/** "Remove animations" is on. */
class PagesWithoutMotionTest : PageMoves(scale = 0f) {
    @Test
    fun `the page still follows the finger, and is gone at once`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        frames(2)
        assertEquals(200f, left(PlacesRoute), 1f)
        release()
        frames(4)
        assertAlone(WeatherRoute)
    }

    @Test
    fun `it is back at once`() {
        show()
        touch(from = BackEventCompat.EDGE_LEFT)
        drag(step = 10, count = 20)
        cancel()
        frames(4)
        assertAlone(PlacesRoute)
    }

    @Test
    fun `the page below is there before the one above it is gone`() {
        show()
        pressBack()
        repeat(6) {
            frames()
            assertTrue("Nothing is on the screen in frame $it", isThere(WeatherRoute) || left(PlacesRoute) == 0f)
        }
        assertAlone(WeatherRoute)
    }

    @Test
    fun `everything else changes at once`() {
        show()
        change { navigation.back() }
        frames(4)
        assertAlone(WeatherRoute)
        change { navigation.open(PlacesRoute) }
        frames(4)
        assertAlone(PlacesRoute)
        change { navigation.select(Tab.Settings) }
        frames(4)
        assertAlone(SettingsRoute)
    }
}
