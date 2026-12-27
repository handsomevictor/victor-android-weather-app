package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.paris
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.alerts.PlaceAlertsState
import io.github.handsomevictor.weather.ui.alerts.WithPlaceAlerts
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** What the user reads stays where it is when other things on the page become higher or lower. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h480dp")
class PagePlaceTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T07:17:00Z")
    private val page = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now).let { forecast ->
        val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!
    }

    /** One more line in the header, one more in the chart, one more in every day, and one card less at the end of the page. */
    private val higher = page.copy(
        station = "Measured at Saint-Maur-des-Fossés, 12.4 km away",
        hours = page.hours!!.copy(rain = page.hours.rain!!.copy(text = "A long sentence about the rain. ".repeat(3))),
        days = page.days!!.copy(days = page.days.days.map { it.copy(condition = "Thunderstorm with hail and many more words") }),
        metrics = page.metrics.take(2),
    )
    private var shown by mutableStateOf<WeatherContent>(WeatherContent.Loaded(page))
    private var below by mutableStateOf(0.dp)

    private fun show() = compose.setContent {
        AppTheme(dark = true) {
            Box(Modifier.fillMaxSize().padding(bottom = below)) { PlacePage(WeatherState(null, "Paris", "Updated 08:17", shown), onRefresh = {}) }
        }
    }

    private fun node() = compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNode()
    private fun position() = node().config[SemanticsProperties.VerticalScrollAxisRange].value().toInt()
    private fun end() = node().config[SemanticsProperties.VerticalScrollAxisRange].maxValue().toInt()
    private fun top(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().positionInRoot.y
    private fun scrollTo(position: Int) {
        node().config[SemanticsActions.ScrollBy].action!!(0f, position - position().toFloat())
        compose.waitForIdle()
        assertEquals(position, position())
    }

    private fun change(to: WeatherPage) {
        shown = WeatherContent.Loaded(to)
        compose.waitForIdle()
    }

    @Test
    fun `the card in front of the user stays, and there and back is the same place`() {
        show()
        val days = page.days!!.title
        for (position in listOf(250, 300)) {
            scrollTo(position)
            val before = top(days)
            change(higher)
            assertTrue("the page has changed above it", position() > position)
            assertEquals(before, top(days))
            change(page)
            assertEquals(position, position())
        }
    }

    @Test
    fun `an alert above does not move what the user reads, and has one gap`() {
        var alerts by mutableStateOf(emptyList<Alert>())
        compose.setContent {
            AppTheme(dark = true) {
                WithPlaceAlerts(PlaceAlertsState(mapOf(paris.id to alerts), now), {}) {
                    // The other cards of a place load their data themselves.
                    PlacePage(WeatherState(null, "Paris", "Updated 08:17", shown), onRefresh = {}, alerts = { AlertsOf(paris, it) })
                }
            }
        }
        compose.waitForIdle()
        val (hours, days) = "Next 8 hours" to page.days!!.title
        val first = top(hours)
        alerts = listOf(alert())
        compose.waitForIdle()
        val card = compose.onNodeWithText("Orange alert", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue("at the top the alert pushes the cards down", top(hours) > first + 48)
        alerts = emptyList()
        compose.waitForIdle()
        assertEquals("$card", first, top(hours))
        scrollTo(300)
        val before = top(days)
        alerts = listOf(alert())
        compose.waitForIdle()
        assertTrue(position() > 300)
        assertEquals(before, top(days))
        alerts = emptyList()
        compose.waitForIdle()
        assertEquals(300, position())
    }

    @Test
    fun `the end stays the end`() {
        show()
        scrollTo(end())
        val before = position()
        change(higher)
        assertEquals(end(), position())
        assertTrue("$before", before != position())
        change(page)
        assertEquals(before, position())
        // The navigation bar goes away for a moment when the colors change.
        below = 48.dp
        compose.waitForIdle()
        assertEquals(end(), position())
        below = 0.dp
        compose.waitForIdle()
        assertEquals(before, position())
    }

    @Test
    fun `the top stays the top, and a small header stays small`() {
        show()
        change(higher)
        assertEquals(0, position())
        change(page)
        // Until the number is as small as it gets, and no further.
        fun number() = compose.onNodeWithText("7°").fetchSemanticsNode().boundsInRoot
        var small = 0
        do {
            val height = number().height
            small += 10
            scrollTo(small)
        } while (number().height < height)
        val before = number()
        change(higher)
        assertEquals(before, number())
        change(page)
        assertEquals(small, position())
    }

    @Test
    fun `a new place is remembered after the user has scrolled`() {
        show()
        scrollTo(300)
        change(higher)
        scrollTo(position() - 60)
        val before = top(page.days!!.title)
        change(page)
        assertEquals(before, top(page.days!!.title))
        assertEquals(240, position())
    }

    @Test
    fun `scrolling only moves the page, and does not lay it out again`() {
        val scroll = ScrollState(0)
        val header = HeaderState(scroll)
        var (pages, cards) = 0 to 0
        compose.setContent {
            val place = remember { PagePlace(scroll, header) }
            val counted = Modifier.fillMaxWidth().height(300.dp).layout { page, constraints ->
                pages++
                page.measure(constraints).let { layout(it.width, it.height) { it.place(0, 0) } }
            }
            PageCards(place, scroll, header, counted) { repeat(5) { Box(Modifier.fillMaxWidth().height(200.dp).layoutId(it)) { cards++ } } }
        }
        compose.waitForIdle()
        val before = pages to cards
        repeat(20) {
            scroll.dispatchRawDelta(20f)
            compose.waitForIdle()
        }
        assertEquals(400, scroll.value)
        assertEquals(before, pages to cards)
    }

    @Test
    fun `the weather begins at the top when it replaces a message`() {
        shown = WeatherContent.Problem(R.string.problem_no_connection)
        show()
        change(page)
        assertEquals(0, position())
    }
}
