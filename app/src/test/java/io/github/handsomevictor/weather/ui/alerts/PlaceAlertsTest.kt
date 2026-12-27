package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.beijing
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.paris
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.weather.PlacePage
import io.github.handsomevictor.weather.ui.weather.WeatherContent
import io.github.handsomevictor.weather.ui.weather.WeatherState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The alerts on the page of a place. The weather could not be loaded there, so its card has one sentence. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1000dp")
class PlaceAlertsTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T15:05:00Z")
    private val weather = ApplicationProvider.getApplicationContext<WeatherApp>().getString(R.string.problem_no_connection)
    private val title = "Orange alert · Strong wind"
    private val opened = mutableListOf<String>()
    private var place by mutableStateOf<Place?>(paris)
    private var state by mutableStateOf<PlaceAlertsState?>(null)

    private fun alertsAt(place: Place, vararg alerts: Alert) = PlaceAlertsState(mapOf(place.id to alerts.toList()), now)

    private fun show() = compose.setContent {
        AppTheme(dark = true) {
            WithPlaceAlerts(state, { opened += it }) {
                val content = WeatherContent.Problem(R.string.problem_no_connection)
                PlacePage(WeatherState(place, title = "Here", subtitle = null, content), onRefresh = {})
            }
        }
    }

    private fun top(text: String) = compose.onNodeWithText(text, substring = true).fetchSemanticsNode().positionInRoot.y
    private fun isThere(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a saved alert is in the first frame of the page`() {
        compose.mainClock.autoAdvance = false
        show()
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("the page waits for the database", false, isThere(weather))
        state = alertsAt(paris, alert())
        val frames = List(40) {
            compose.mainClock.advanceTimeByFrame()
            if (isThere(weather)) top(weather) to isThere(title) else null
        }.filterNotNull()
        assertTrue("$frames", frames.size > 30)
        assertEquals("nothing moves, and the alert is always there", setOf(frames.last().first to true), frames.toSet())
        compose.onNodeWithText(title, substring = true).performClick()
        assertEquals(listOf(alert().id), opened)
    }

    @Test
    fun `the weather does not wait long for the alerts`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeBy(400)
        assertTrue(isThere(weather))
    }

    @Test
    fun `without an alert there is no gap, and the last one closes its gap gently`() {
        state = alertsAt(paris)
        // Without a place the page has nothing for alerts at all.
        place = null
        show()
        compose.waitForIdle()
        val without = top(weather)
        place = paris
        compose.waitForIdle()
        assertEquals(without, top(weather))
        compose.mainClock.autoAdvance = false
        fun framesAfter(change: () -> Unit): List<Float> {
            change()
            return List(80) {
                compose.mainClock.advanceTimeByFrame()
                top(weather)
            }
        }
        val down = framesAfter { state = alertsAt(paris, alert()) }
        val height = down.last() - without
        assertTrue("$down", height > 48 && down.zipWithNext().all { (a, b) -> b >= a && b - a < height / 3 })
        val up = framesAfter { state = alertsAt(paris) }
        assertEquals(without, up.last())
        assertTrue("$up", up.zipWithNext().all { (a, b) -> b <= a && a - b < height / 3 })
        // Slower and slower: no jump at the end.
        assertTrue("$up", up.zipWithNext { a, b -> a - b }.dropLastWhile { it == 0f }.last() < 4)
    }

    @Test
    fun `while the phone moves the cards stay until its new place is known`() {
        state = alertsAt(paris, alert())
        show()
        compose.waitForIdle()
        val moved = paris.copy(name = "Beijing", point = beijing.point)
        place = moved
        compose.waitForIdle()
        assertTrue(isThere(title))
        state = alertsAt(moved)
        compose.waitForIdle()
        assertEquals(false, isThere(title))
    }

    @Test
    fun `the page of a deleted place keeps its cards until it is gone`() {
        state = alertsAt(paris, alert())
        show()
        state = PlaceAlertsState(emptyMap(), now)
        compose.waitForIdle()
        assertTrue(isThere(title))
    }
}
