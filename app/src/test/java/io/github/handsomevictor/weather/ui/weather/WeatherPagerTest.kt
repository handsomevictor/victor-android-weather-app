package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Velocity
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.assertFollowsLanguage
import io.github.handsomevictor.weather.ui.listen
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.readingOrder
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
import kotlin.math.abs

/** Several places side by side: swiping, the dots, and the chart that keeps its own movement. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class WeatherPagerTest {
    @get:Rule
    val compose = createComposeRule()

    private val open = OpenPlace()
    private var places by mutableStateOf(linkedMapOf(HERE to "Paris", RIO to "Rio de Janeiro", ISLAND to "Reykjavik"))
    private val taps = mutableListOf<HapticFeedbackType>()
    private val composed = mutableSetOf<Long>()
    private val rest = Rest()

    /** What was left of the movements at the ends of whatever was moved. */
    private class Rest {
        var distance = 0f
        var velocity = 0f
    }

    private class Edge(private val rest: Rest) : OverscrollEffect {
        override val isInProgress = false
        override val node = object : Modifier.Node() {}

        override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset =
            performScroll(delta).also { rest.distance += delta.x - it.x }

        override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
            rest.velocity += velocity.x - performFling(velocity).x
        }
    }

    private data class Edges(val rest: Rest) : OverscrollFactory {
        override fun createOverscrollEffect() = Edge(rest)
    }

    private val state by lazy {
        val now = Instant.parse("2026-12-23T07:17:00Z")
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
        val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        val page = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!
        WeatherState(null, "", "Updated 08:17", WeatherContent.Loaded(page))
    }

    private fun show(edges: OverscrollFactory? = null, wait: Boolean = true) {
        compose.setContent {
            AppTheme(dark = true) {
                CompositionLocalProvider(
                    LocalHapticFeedback provides object : HapticFeedback {
                        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                            taps += hapticFeedbackType
                        }
                    },
                    LocalOverscrollFactory provides (edges ?: LocalOverscrollFactory.current),
                ) {
                    WeatherPager(places.keys.toList(), open, onOpenPlaces = {}) { page, _, away ->
                        SideEffect { composed += page }
                        PlacePage(state.copy(title = places[page] ?: "gone"), onRefresh = {}, away = away)
                    }
                }
            }
        }
        if (!wait) return
        // The pages beside the open one are ready after the first moments.
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test
    fun `a screen reader begins with the name of the open place, also between two others`() {
        listen(ApplicationProvider.getApplicationContext())
        open.open(RIO)
        show()
        val beginning = listOf(
            "Rio de Janeiro", "Updated 08:17", "Place 2 of 3", "Add a place", "Language: English. Switch to 中文.", "7°",
            "Overcast · High 10°, low 6°", "Feels like 4° · 1° colder than yesterday", "Next 8 hours",
        )
        assertEquals(beginning, compose.readingOrder().take(beginning.size))
    }

    private fun name(key: Long) = compose.onNodeWithText(places.getValue(key))

    private fun assertOpen(key: Long) {
        compose.waitForIdle()
        name(key).assertIsDisplayed()
        assertEquals("starts at the left", 16f, name(key).fetchSemanticsNode().positionInRoot.x, 0.5f)
        assertEquals(key, open.shown.value)
        compose.onNodeWithContentDescription("Place ${places.keys.indexOf(key) + 1} of ${places.size}").assertIsDisplayed()
    }

    /** Below the charts, on the forecast of the next days. */
    private fun swipePage(by: Float, steps: Int = 10) = compose.onRoot().performTouchInput { drag(Offset(if (by < 0) 330f else 80f, 620f), by, steps) }

    private fun TouchInjectionScope.drag(from: Offset, by: Float, steps: Int) {
        down(from)
        repeat(steps) { moveBy(Offset(by / steps, 0f)) }
        up()
    }

    private fun chart() = compose.onAllNodesWithContentDescription("Next 8 hours", substring = true).let { charts ->
        charts[charts.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.left < 411 && it.boundsInRoot.right > 0 }]
    }
    private fun chartScroll() = chart().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]

    @Test
    fun `a swipe opens the next place, the dots follow, and it can be felt`() {
        show()
        assertOpen(HERE)
        assertEquals(emptyList<HapticFeedbackType>(), taps)
        swipePage(by = -250f)
        assertOpen(RIO)
        assertEquals(listOf(HapticFeedbackType.SegmentTick), taps)
        swipePage(by = -250f)
        assertOpen(ISLAND)
        swipePage(by = 250f)
        assertOpen(RIO)
        assertEquals(3, taps.size)
        // Too short to mean it.
        swipePage(by = 40f, steps = 40)
        assertOpen(RIO)
        assertEquals("nothing has changed, so nothing is felt", 3, taps.size)
    }

    /** A quick finger is only on the glass for some milliseconds, and a busy phone passes on only a few of its positions. */
    @Test
    fun `a short flick turns the page every time, however few events it has`() {
        open.open(RIO)
        show()
        val lost = mutableListOf<String>()
        for (way in listOf(115f, 190f)) for (millis in listOf(60L, 80L, 100L)) for (events in 1..4) for (rest in listOf(1L, 45L)) for (side in listOf(-1, 1)) {
            open.open(RIO)
            compose.waitForIdle()
            compose.onRoot().performTouchInput {
                down(Offset(200f - side * way / 2, 620f))
                // All of the way in the first milliseconds, then a pause before the finger is up.
                repeat(events) { moveBy(Offset(side * way / events, 0f), delayMillis = (millis - rest) / events) }
                advanceEventTime(rest)
                up()
            }
            compose.waitForIdle()
            if (open.shown.value != if (side < 0) ISLAND else HERE) lost += "${side * way} dp in $millis ms with $events events and $rest ms before the end"
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test
    fun `every text follows the language, also the description of the dots`() {
        open.open(RIO)
        compose.assertFollowsLanguage {
            val resources = LocalResources.current
            // The model does this: it makes the page again when the language changes.
            val now = Instant.parse("2026-12-23T07:17:00Z")
            val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
            val page = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!
            WeatherPager(places.keys.toList(), open, onOpenPlaces = {}) { key, _, away ->
                PlacePage(WeatherState(null, "$key", null, WeatherContent.Loaded(page), isUpdating = true), onRefresh = {}, away = away)
            }
        }
    }

    @Test
    fun `the chart never moves the page, also not at its ends`() {
        open.open(RIO)
        show(Edges(rest))
        assertOpen(RIO)
        fun dragChart(by: Float, steps: Int) {
            val before = compose.onNodeWithText("Rio de Janeiro").fetchSemanticsNode().positionInRoot
            compose.mainClock.autoAdvance = false
            chart().performTouchInput { down(center.copy(x = if (by < 0) 350f else 60f)) }
            repeat(steps) {
                chart().performTouchInput { moveBy(Offset(by / steps, 0f)) }
                compose.mainClock.advanceTimeByFrame()
                assertEquals("the page stands still", before, compose.onNodeWithText("Rio de Janeiro").fetchSemanticsNode().positionInRoot)
            }
            chart().performTouchInput { up() }
            repeat(60) {
                compose.mainClock.advanceTimeByFrame()
                assertEquals("also afterwards", before, compose.onNodeWithText("Rio de Janeiro").fetchSemanticsNode().positionInRoot)
            }
            compose.mainClock.autoAdvance = true
            assertOpen(RIO)
        }
        // At the beginning, towards the place before.
        dragChart(by = 280f, steps = 20)
        assertEquals(0f, chartScroll().value())
        assertTrue("the chart stretches: ${rest.distance}", rest.distance > 200)
        // To the end, and further.
        repeat(8) { dragChart(by = -300f, steps = 4) }
        assertEquals(chartScroll().maxValue(), chartScroll().value())
        rest.distance = 0f
        rest.velocity = 0f
        dragChart(by = -280f, steps = 20)
        assertTrue("the chart stretches: ${rest.distance}", rest.distance < -200)
        dragChart(by = -300f, steps = 3)
        assertTrue("a quick movement ends in the edge: ${rest.velocity}", rest.velocity < -500)
        assertEquals(emptyList<HapticFeedbackType>(), taps)
    }

    /** Six frames, as a quick finger. Then the time goes on by [pause]. */
    private fun swipeQuickly(from: Offset, by: Float, pause: Long) {
        compose.onRoot().performTouchInput { down(from) }
        repeat(6) {
            compose.onRoot().performTouchInput { moveBy(Offset(by / 6, 0f)) }
            compose.mainClock.advanceTimeByFrame()
        }
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(pause, ignoreFrameDuration = true)
    }

    /** The next finger can come down while the chart or its edge still moves. */
    @Test
    fun `quick swipes on the chart never move the page, whatever the pause between them`() {
        open.open(RIO)
        show()
        compose.mainClock.autoAdvance = false
        val before = name(RIO).fetchSemanticsNode().positionInRoot
        val moved = mutableListOf<String>()
        for (by in listOf(-300f, 300f)) for (pause in 0L..300L step 10) {
            val from = chart().fetchSemanticsNode().boundsInRoot.center.copy(x = if (by < 0) 355f else 55f)
            repeat(8) { swipeQuickly(from, by, pause) }
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals("the end of the chart", if (by < 0) chartScroll().maxValue() else 0f, chartScroll().value())
            val now = compose.onNodeWithText("Rio de Janeiro").fetchSemanticsNode().positionInRoot
            if (now != before || open.shown.value != RIO) {
                moved += "$by with $pause ms: ${open.shown.value} at $now"
                open.open(RIO)
                compose.mainClock.advanceTimeBy(1_000)
            }
        }
        assertEquals(emptyList<String>(), moved)
        assertEquals(emptyList<HapticFeedbackType>(), taps)
    }

    private fun charts() = compose.onAllNodesWithContentDescription("Next 8 hours", substring = true).fetchSemanticsNodes()

    /** The place goes on to its end although the finger is on the chart, and the chart moves with the finger. */
    @Test
    fun `a finger on the chart does not hold or turn a page that is on its way`() {
        show()
        compose.mainClock.autoAdvance = false
        val wrong = mutableListOf<String>()
        for (page in listOf(-250f, 250f)) for (finger in listOf(-120f, 120f)) for (pause in 0L..300L step 10) {
            open.open(RIO)
            compose.mainClock.advanceTimeBy(1_000)
            charts().forEach { chart ->
                val scroll = chart.config[SemanticsProperties.HorizontalScrollAxisRange]
                compose.runOnUiThread { chart.config[SemanticsActions.ScrollBy].action!!(400 - scroll.value(), 0f) }
            }
            compose.mainClock.advanceTimeBy(1_000)
            swipeQuickly(Offset(if (page < 0) 330f else 80f, 620f), page, pause)
            val touched = charts().maxBy { it.boundsInRoot.width }
            val scroll = touched.config[SemanticsProperties.HorizontalScrollAxisRange]
            val before = scroll.value()
            compose.onRoot().performTouchInput { down(touched.boundsInRoot.center) }
            repeat(6) {
                compose.onRoot().performTouchInput { moveBy(Offset(finger / 6, 0f)) }
                compose.mainClock.advanceTimeByFrame()
            }
            // The finger is still there.
            compose.mainClock.advanceTimeBy(600)
            val wanted = if (page < 0) ISLAND else HERE
            val case = "page by $page, after $pause ms the finger by $finger"
            if (open.shown.value != wanted) wrong += "$case: ${open.shown.value} is open"
            if (abs(before - scroll.value() - finger) > 20) wrong += "$case: the chart went from $before to ${scroll.value()}"
            compose.onRoot().performTouchInput { up() }
            compose.mainClock.advanceTimeBy(1_000)
            if (open.shown.value != wanted) wrong += "$case: ${open.shown.value} is open afterwards"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** The gap between their charts runs across the screen. A swipe on the chart can begin there by chance. */
    @Test
    fun `a finger between the charts of two pages on their way turns no page, but moves the list`() {
        show()
        compose.mainClock.autoAdvance = false
        val touched = mutableListOf<Float>()
        val wrong = mutableListOf<String>()
        for (page in listOf(-250f, 250f)) for (finger in listOf(Offset(-150f, 0f), Offset(150f, 0f), Offset(0f, -150f))) for (pause in 0L..200L step 16) {
            open.open(RIO)
            compose.mainClock.advanceTimeBy(1_000)
            swipeQuickly(Offset(if (page < 0) 330f else 80f, 620f), page, pause)
            val boxes = charts().map { it.boundsInRoot }.sortedBy { it.left }
            val (left, right) = boxes.zipWithNext().firstOrNull { (left, right) -> right.left - left.right in 10f..40f } ?: continue
            val between = Offset((left.right + right.left) / 2, right.center.y)
            touched += between.x
            compose.onRoot().performTouchInput { down(between) }
            repeat(6) {
                compose.onRoot().performTouchInput { moveBy(finger / 6f) }
                compose.mainClock.advanceTimeByFrame()
            }
            compose.onRoot().performTouchInput { up() }
            compose.mainClock.advanceTimeBy(1_500)
            val wanted = if (page < 0) ISLAND else HERE
            val case = "page by $page, after $pause ms the finger at $between by $finger"
            if (open.shown.value != wanted) wrong += "$case: ${open.shown.value} is open"
            val hasMoved = charts().none { abs(it.boundsInRoot.center.y - between.y) < 5 }
            if (hasMoved != (finger.y != 0f)) wrong += "$case: the list has moved: $hasMoved"
            if (hasMoved) compose.onRoot().performTouchInput { swipe(Offset(180f, 300f), Offset(180f, 700f), 100) }
        }
        assertEquals(emptyList<String>(), wrong)
        assertTrue("$touched", touched.size > 12)
    }

    @Test
    fun `a finger beside the chart holds a page that is on its way at once`() {
        show()
        compose.mainClock.autoAdvance = false
        swipeQuickly(Offset(330f, 620f), by = -250f, pause = 48)
        fun position() = name(RIO).fetchSemanticsNode().positionInRoot.x
        val moving = position()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("it moves: from $moving to ${position()}", position() < moving - 1)
        compose.onRoot().performTouchInput { down(Offset(200f, 620f)) }
        // The finger is on the page from the next frame on.
        compose.mainClock.advanceTimeByFrame()
        val held = position()
        assertTrue("it is still on its way: $held", held > 20)
        compose.mainClock.advanceTimeBy(300)
        assertEquals("the page stands still", held, position(), 0.5f)
        compose.onRoot().performTouchInput { moveBy(Offset(5f, 0f)) }
        compose.mainClock.advanceTimeByFrame()
        assertEquals("and follows every small movement", held + 5, position(), 0.5f)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun `a screen reader can turn the pages`() {
        show()
        val pages = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.PageRight))
        pages.performSemanticsAction(SemanticsActions.PageLeft)
        assertOpen(HERE)
        pages.performSemanticsAction(SemanticsActions.PageRight)
        assertOpen(RIO)
        pages.performSemanticsAction(SemanticsActions.PageRight)
        assertOpen(ISLAND)
        pages.performSemanticsAction(SemanticsActions.ScrollBy) { it(-411f, 0f) }
        assertOpen(RIO)
        pages.performSemanticsAction(SemanticsActions.ScrollToIndex) { it(0) }
        assertOpen(HERE)
    }

    /** The end of a fling started the pages for one frame, and they took the finger that came down in it. */
    @Test
    fun `quick swipes down the page are never lost`() {
        show()
        compose.mainClock.autoAdvance = false
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange).and(isOnScreen)).fetchSemanticsNode()
        val scroll = page.config[SemanticsProperties.VerticalScrollAxisRange]
        val lost = mutableListOf<String>()
        fun drag(by: Float, then: Long): Float {
            val before = scroll.value()
            compose.onRoot().performTouchInput { down(Offset(200f, if (by < 0) 700f else 500f)) }
            repeat(6) {
                compose.onRoot().performTouchInput { moveBy(Offset(0f, by / 6)) }
                compose.mainClock.advanceTimeByFrame()
            }
            compose.onRoot().performTouchInput { up() }
            val moved = scroll.value() - before
            compose.mainClock.advanceTimeBy(then, ignoreFrameDuration = true)
            return moved
        }
        for (pause in 0L..300L step 10) {
            compose.runOnUiThread { page.config[SemanticsActions.ScrollBy].action!!(0f, -scroll.value()) }
            compose.mainClock.advanceTimeBy(1_000)
            // To the end of the page, where a fling is short.
            repeat(6) { drag(by = -300f, then = pause) }
            val back = drag(by = 200f, then = 1_000)
            if (back > -100) lost += "after $pause ms: $back"
        }
        assertEquals(emptyList<String>(), lost)
    }

    @Test
    fun `a finger that turns round at the end of the chart moves the chart back`() {
        open.open(RIO)
        show(Edges(rest))
        compose.mainClock.autoAdvance = false
        chart().performTouchInput { down(center) }
        repeat(10) {
            chart().performTouchInput { moveBy(Offset(15f, 0f)) }
            compose.mainClock.advanceTimeByFrame()
        }
        assertEquals(0f, chartScroll().value())
        repeat(10) {
            chart().performTouchInput { moveBy(Offset(-15f, 0f)) }
            compose.mainClock.advanceTimeByFrame()
        }
        assertEquals(150f, chartScroll().value(), 1f)
        chart().performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        assertOpen(RIO)
    }

    @Test
    fun `the buttons and the dots stand still while the page moves with the finger`() {
        show()
        fun top() = listOf("Add a place", "Place 1 of 3").map { compose.onNode(hasContentDescription(it)).fetchSemanticsNode().boundsInRoot }
        val before = top()
        compose.mainClock.autoAdvance = false
        compose.onRoot().performTouchInput { down(Offset(330f, 620f)) }
        // The first movement is needed to see its direction.
        compose.onRoot().performTouchInput { moveBy(Offset(-30f, 0f)) }
        compose.mainClock.advanceTimeByFrame()
        val start = name(HERE).fetchSemanticsNode().positionInRoot.x
        for (step in 1..9) {
            compose.onRoot().performTouchInput { moveBy(Offset(-15f, 0f)) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals("the page is where the finger is", start - 15 * step, name(HERE).fetchSemanticsNode().positionInRoot.x, 1f)
            assertEquals("the next one is beside it", 411f, name(RIO).fetchSemanticsNode().positionInRoot.x - name(HERE).fetchSemanticsNode().positionInRoot.x, 1f)
            assertEquals(before, top())
        }
    }

    @Test
    fun `the open place stays open when the list changes`() {
        open.open(RIO)
        show()
        assertOpen(RIO)
        places = linkedMapOf(HERE to "Paris", ISLAND to "Reykjavik", RIO to "Rio de Janeiro")
        assertOpen(RIO)
        places = linkedMapOf(HERE to "Paris", RIO to "Rio de Janeiro")
        assertOpen(RIO)
        places = linkedMapOf(HERE to "Paris")
        compose.waitForIdle()
        name(HERE).assertIsDisplayed()
        assertEquals(HERE, open.shown.value)
        assertEquals("one place needs no dots", 0, compose.onAllNodesWithContentDescription("Place", substring = true).fetchSemanticsNodes().size)
        assertEquals(emptyList<HapticFeedbackType>(), taps)
    }

    @Test
    fun `a place from the list is open in the first frame`() {
        open.open(ISLAND)
        compose.mainClock.autoAdvance = false
        show(wait = false)
        name(ISLAND).assertIsDisplayed()
        assertEquals("no other page was there before", setOf(ISLAND), composed)
        compose.mainClock.advanceTimeBy(100)
        assertEquals(null, open.wanted.value)

        // Also when the page is already there, and when the place comes later than the wish.
        open.open(4L)
        compose.mainClock.advanceTimeBy(100)
        assertOpen(ISLAND)
        places = linkedMapOf(HERE to "Paris", RIO to "Rio de Janeiro", ISLAND to "Reykjavik", 4L to "Orly")
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertOpen(4L)
        assertEquals("a tap in the list is no swipe", emptyList<HapticFeedbackType>(), taps)
    }

    @Test
    fun `the page is at the same place again after another page of the app`() {
        var isThere by mutableStateOf(true)
        open.open(RIO)
        compose.setContent {
            AppTheme(dark = true) {
                if (isThere) WeatherPager(places.keys.toList(), open, onOpenPlaces = {}) { page, _, away ->
                    PlacePage(state.copy(title = places.getValue(page)), onRefresh = {}, away = away)
                }
            }
        }
        assertOpen(RIO)
        isThere = false
        compose.waitForIdle()
        // The user has changed the order there.
        places = linkedMapOf(HERE to "Paris", ISLAND to "Reykjavik", RIO to "Rio de Janeiro")
        isThere = true
        assertOpen(RIO)
    }

    /** The pages beside the open one are there as well. */
    private val isOnScreen = SemanticsMatcher("is on the screen") { it.boundsInRoot.left < 200 && it.boundsInRoot.right > 200 }

    private companion object {
        const val RIO = 7L
        const val ISLAND = 9L
    }
}
