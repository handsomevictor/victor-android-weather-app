package io.github.handsomevictor.weather.ui.weather

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.listen
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.readingOrder
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.WithFontSize
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class WeatherScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T07:17:00Z")

    private fun loaded(change: (WeatherPage) -> WeatherPage = { it }): WeatherState {
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
        val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        val page = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!
        return WeatherState(null, "Paris", "My location · Updated 08:17", WeatherContent.Loaded(change(page)))
    }

    /** With only one place. */
    @Composable
    private fun WeatherScreen(state: WeatherState, onRefresh: () -> Unit, onOpenPlaces: () -> Unit, drawChart: Boolean = false) =
        WeatherPager(listOf(HERE), remember { OpenPlace() }, onOpenPlaces) { _, _, away ->
            PlacePage(state, onRefresh, away = away, drawChart = drawChart)
        }

    private fun show(state: WeatherState, onRefresh: () -> Unit = {}) = compose.setContent {
        AppTheme(dark = true) { WeatherScreen(state, onRefresh, onOpenPlaces = {}) }
    }

    private fun page() = compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    private fun chart() = compose.onNode(hasContentDescription("Next 8 hours", substring = true))
    private fun scrolled() = page().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    private fun chartScrolled() = chart().fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].value()

    private fun scrollBy(pixels: Float) {
        page().fetchSemanticsNode().config[SemanticsActions.ScrollBy].action!!(0f, pixels)
        compose.waitForIdle()
    }

    @Test
    fun `the large number shrinks steadily into the bar and comes back the same way`() {
        show(loaded())
        fun bounds() = compose.onNodeWithText("7°").fetchSemanticsNode().boundsInRoot
        val down = List(12) { bounds().also { scrollBy(20f) } }
        assertTrue("the height never grows: $down", down.zipWithNext().all { (a, b) -> b.height <= a.height })
        assertTrue("it never moves down: $down", down.zipWithNext().all { (a, b) -> b.top <= a.top })
        assertTrue("every step is small: $down", down.zipWithNext().all { (a, b) -> a.height - b.height < 25 && a.top - b.top < 20 })
        assertTrue("it is a quarter as high in the end", down.last().height < down.first().height * 0.27f)
        // Then it stays where it is.
        val pinned = bounds()
        scrollBy(300f)
        assertEquals(pinned, bounds())
        scrollBy(-10_000f)
        assertEquals(down.first(), bounds())
    }

    @Test
    fun `the short form stays beside the number when the temperature changes`() {
        fun state(degrees: Int) = loaded { it.copy(temperature = "$degrees°", degrees = degrees) }
        var state by mutableStateOf(state(7))
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, onRefresh = {}, onOpenPlaces = {}) } }
        val summary = (state.content as WeatherContent.Loaded).page.summary!!
        fun shortForm() = compose.onAllNodesWithText(summary).fetchSemanticsNodes().minBy { it.size.height }.boundsInRoot
        scrollBy(2_000f)
        val before = shortForm()
        assertTrue("below the name", before.top >= compose.onNodeWithText("Paris").fetchSemanticsNode().boundsInRoot.bottom)
        for (degrees in listOf(8, 6, 9, -1, 7)) {
            state = state(degrees)
            compose.waitForIdle()
            assertEquals("at $degrees", before.top, shortForm().top, 1f)
        }
        assertEquals(before, shortForm())
    }

    @Test
    fun `a finger moves the chart or the page, never both`() {
        show(loaded())
        chart().performTouchInput { swipeLeft(startX = 300f, endX = 100f) }
        compose.waitForIdle()
        assertTrue(chartScrolled() > 0)
        assertEquals(0f, scrolled())

        val before = chartScrolled()
        chart().performTouchInput { swipe(start = Offset(200f, 80f), end = Offset(200f, -120f)) }
        compose.waitForIdle()
        assertEquals(before, chartScrolled())
        assertTrue(scrolled() > 0)
    }

    @Test
    fun `the page and the chart go on without a pause when the finger leaves`() {
        show(loaded())
        compose.mainClock.autoAdvance = false
        fun TouchInjectionScope.flick(x: Float, y: Float) {
            down(center)
            repeat(6) { moveBy(Offset(x, y)) }
            up()
        }
        // The chart first: afterwards the page has moved it below the header.
        chart().performTouchInput { flick(x = -30f, y = 0f) }
        var before = chartScrolled()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("the chart moves in the second frame at the latest", chartScrolled() > before + 5)

        compose.mainClock.advanceTimeBy(3_000)
        page().performTouchInput { flick(x = 0f, y = -30f) }
        before = scrolled()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertTrue("so does the page", scrolled() > before + 5)
    }

    @Test
    fun `everything that can be tapped has a name and is large enough`() {
        show(loaded())
        val targets = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        val (links, buttons) = targets.partition { SemanticsProperties.Text in it.config }
        assertEquals(listOf("Data: Open-Meteo.com · updated when opened, at most hourly"), links.map { it.config[SemanticsProperties.Text].single().text })
        assertEquals(listOf("Add a place", "Language: English. Switch to 中文."), buttons.map { it.config[SemanticsProperties.ContentDescription].single() })
        val smallest = with(compose.density) { 48.dp.toPx() }
        assertTrue(targets.all { it.size.width >= smallest && it.size.height >= smallest })
    }

    @Test
    fun `a problem has a sentence and a button in the place of the weather`() {
        var tries = 0
        show(WeatherState(null, "Paris", null, WeatherContent.Problem(R.string.problem_no_connection)), onRefresh = { tries++ })
        compose.onNodeWithText("There is no internet connection.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, tries)
    }

    @Test
    fun `a screen reader can refresh without the gesture, and says what has come of it`() {
        var tries = 0
        var state by mutableStateOf(loaded())
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, onRefresh = { tries++ }, onOpenPlaces = {}) } }
        fun line() = compose.onNodeWithText("My location", substring = true).fetchSemanticsNode().config
        val action = line()[SemanticsActions.CustomActions].single()
        assertEquals("Refresh", action.label)
        assertTrue(action.action())
        assertEquals(1, tries)

        assertEquals("nobody has asked", null, line().getOrNull(SemanticsProperties.LiveRegion))
        state = state.copy(isPulled = true)
        compose.waitForIdle()
        assertEquals(LiveRegionMode.Polite, line().getOrNull(SemanticsProperties.LiveRegion))
        compose.mainClock.autoAdvance = false
        state = state.copy(isPulled = false, subtitle = "My location · Updated 08:19")
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("while the new time is there", LiveRegionMode.Polite, line().getOrNull(SemanticsProperties.LiveRegion))
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(null, line().getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `the skeleton is as high as the page that replaces it`() {
        var state by mutableStateOf(WeatherState(null, "Paris", null, WeatherContent.Loading))
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, {}, {}) } }
        compose.mainClock.advanceTimeBy(50)
        fun top() = compose.onNodeWithText("Next 8 hours").fetchSemanticsNode().boundsInRoot.top
        val before = top()
        state = loaded()
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(before, top(), 2f)
        compose.onNodeWithContentDescription("Today: Overcast, chance of rain 8%, low 6°, high 10°").assertExists()
    }

    /** Where the titles of the cards are in the first frame with the weather, and where they stay. */
    private fun firstAndLastTops(): List<Pair<Float, Float>> {
        var state by mutableStateOf(loading)
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, {}, {}) } }
        compose.mainClock.advanceTimeBy(200)
        state = loaded()
        // The skeleton has the same titles, so wait for a text that only the weather has.
        compose.mainClock.advanceTimeUntil { compose.onAllNodesWithText("7°").fetchSemanticsNodes().isNotEmpty() }
        fun tops() = listOf("Next 8 hours", "-day forecast").map { compose.onNodeWithText(it, substring = true).fetchSemanticsNode().positionInRoot.y }
        val first = tops()
        compose.mainClock.advanceTimeBy(3_000)
        return first zip tops()
    }

    private val loading = WeatherState(null, "Paris", null, WeatherContent.Loading)

    @Test
    fun `without animations all cards are in their places at once`() {
        val resolver = ApplicationProvider.getApplicationContext<WeatherApp>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        for ((first, last) in firstAndLastTops()) assertEquals(last, first)
    }

    @Test
    fun `without animations the chart and the number change in one frame`() {
        val resolver = ApplicationProvider.getApplicationContext<WeatherApp>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        var state by mutableStateOf(loading)
        compose.mainClock.autoAdvance = false
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, {}, {}, drawChart = true) } }
        compose.mainClock.advanceTimeBy(200)
        fun picture() = IntArray(411 * 400).also { pixels ->
            val image = compose.onRoot().captureToImage().toPixelMap()
            for (i in pixels.indices) pixels[i] = image[i % 411, i / 411].toArgb()
        }
        for (next in listOf(loaded(), loaded { it.copy(temperature = "12°", degrees = 12, hours = it.hours!!.copy(hours = it.hours.hours.drop(2))) })) {
            state = next
            compose.mainClock.advanceTimeUntil {
                compose.onAllNodesWithText((next.content as WeatherContent.Loaded).page.temperature).fetchSemanticsNodes().isNotEmpty()
            }
            val first = picture()
            compose.mainClock.advanceTimeBy(2_000)
            assertArrayEquals(first, picture())
        }
    }

    @Test
    fun `with animations the cards move in`() {
        for ((first, last) in firstAndLastTops()) assertTrue("$first, $last", first > last + 5)
    }

    @Test
    fun `the page stays where it is when the name of the place is found`() {
        var state by mutableStateOf(loaded().copy(title = "当前位置"))
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, {}, {}) } }
        fun tops() = listOf("7°", "Next 8 hours").map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
        val before = tops()
        state = loaded()
        assertEquals(before, tops())
    }

    @Test
    fun `the name and the buttons stay where they are in every state`() {
        val contents = listOf(WeatherContent.Loading, WeatherContent.Problem(R.string.problem_no_connection), loaded().content)
        var state by mutableStateOf(loading)
        compose.setContent { AppTheme(dark = true) { WeatherScreen(state, {}, {}) } }
        val places = contents.map { content ->
            state = state.copy(subtitle = "Updated 08:17".takeIf { content is WeatherContent.Loaded }, content = content)
            compose.onNodeWithText("Paris").fetchSemanticsNode().positionInRoot to compose.onNodeWithContentDescription("Add a place").fetchSemanticsNode().positionInRoot
        }
        assertEquals(1, places.toSet().size)
    }

    @Test
    fun `without a place, the title is beside the middle of the buttons`() {
        show(WeatherState(null, "Victor Weather", null, WeatherContent.NeedsLocation))
        val title = compose.onNodeWithText("Victor Weather").fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithContentDescription("Add a place").fetchSemanticsNode().boundsInRoot
        assertEquals(button.center.y, title.center.y, 3f)
    }

    @Test
    fun `a slow connection is explained`() {
        compose.mainClock.autoAdvance = false
        show(loading)
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithText("Waiting for your location or the connection", substring = true).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Waiting for your location or the connection", substring = true).assertExists()
    }

    /** In both languages, from a normal phone to the smallest one, and with the largest fonts. */
    private fun checkTexts() {
        var fontScale by mutableStateOf(1f)
        val state = loaded { page ->
            page.copy(
                station = "Measured at Saint-Maur-des-Fossés, 12.4 km away",
                // The longest names and the widest numbers.
                days = page.days!!.copy(days = page.days.days.mapIndexed { i, day ->
                    if (i == 2) day.copy(condition = LONGEST, chance = "100%", low = "-25°", high = "-18°") else day
                }),
            )
        }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) { WeatherScreen(state.copy(title = "Saint-Paul-Trois-Châteaux"), {}, {}) }
            }
        }
        // The places where a line may break are not part of the text.
        compose.onNodeWithText("Saint-Paul-Trois-Châteaux").assertExists()
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            compose.assertPageFits("at $scale")
            val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(nodes.size > 5)
            val metrics = compose.onAllNodes(isMetric, useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals(6, metrics.size)
            for (line in metrics) for (text in line.children) {
                val (top, bottom) = text.positionInRoot.y - line.positionInRoot.y to line.size.height - text.size.height
                assertTrue("${text.config} leaves its line at $scale: $top of $bottom", top >= 0 && top <= bottom)
            }
            for (node in nodes) {
                val layout = node.layout()
                val text = layout.layoutInput.text.text
                val fits = !layout.multiParagraph.didExceedMaxLines && layout.multiParagraph.height <= layout.size.height + 1 &&
                    // The width, because the right end of a centred line is measured in all of the room that it could have.
                    (0 until layout.lineCount).all { layout.getLineRight(it) - layout.getLineLeft(it) <= layout.size.width + 1 }
                assertTrue("$text is cut at $scale", fits)
                for (line in 0 until layout.lineCount - 1) {
                    val end = layout.getLineEnd(line)
                    assertTrue("$text breaks inside of a word at $scale", !(text[end - 1].isAsciiLetter() && text[end].isAsciiLetter()))
                }
            }
        }
    }

    /** Small tiles side by side had broken words when Android shows everything smaller. */
    private fun checkTable(isBelow: Boolean) {
        val state = loaded()
        show(state)
        val lines = compose.onAllNodes(isMetric, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals((state.content as WeatherContent.Loaded).page.metrics.size, lines.size)
        for ((above, below) in lines.zipWithNext()) {
            assertTrue("$above, $below", below.top >= above.bottom)
            assertEquals("a column of its own", above.left to above.right, below.left to below.right)
        }
        for (line in compose.onAllNodes(isMetric, useUnmergedTree = true).fetchSemanticsNodes()) {
            val (name, value) = line.children.map { it.boundsInRoot }
            if (isBelow) assertTrue("$name, $value", value.top >= name.bottom - 1) else assertTrue("$name, $value", value.left >= name.right && value.right >= line.boundsInRoot.right - 1)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `each value has a line, with its name at the left and the number at the right`() = checkTable(isBelow = false)

    /** Of a phone where everything is set to be shown as small as possible. */
    @Test
    @Config(qualifiers = "w600dp-h3000dp")
    fun `a wide page has the same table`() = checkTable(isBelow = false)

    /** The charts and the columns are measured by hand, and must not keep what they have measured before. */
    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `an open page with a new font size looks like one that is opened with it`() {
        var size by mutableStateOf(FontSize.Standard)
        var visit by mutableIntStateOf(0)
        val state = loaded()
        compose.setContent {
            WithFontSize(size) { AppTheme(dark = true) { key(visit) { WeatherScreen(state, {}, {}) } } }
        }
        fun picture() = compose.onRoot().captureToImage().toPixelMap().buffer
        var last = picture()
        for (next in listOf(FontSize.VeryLarge, FontSize.Small)) {
            size = next
            val changed = picture()
            visit++
            assertArrayEquals("$next", picture(), changed)
            assertFalse("$next has changed nothing", changed.contentEquals(last))
            last = changed
        }
    }

    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

    /** One of the lines of the table. */
    private val isMetric = SemanticsMatcher("is a metric") { node ->
        node.config.isMergingSemanticsOfDescendants && node.children.size == 2 && node.children.all { SemanticsProperties.Text in it.config }
    }

    private fun SemanticsNode.layout(): TextLayoutResult =
        mutableListOf<TextLayoutResult>().also { config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(it) }.single()

    @Test
    @Config(qualifiers = "w411dp-h2400dp")
    fun `every text can be read in both themes`() {
        val states = listOf(
            loaded { it.copy(station = "Measured at Saint-Maur-des-Fossés, 12.4 km away") },
            WeatherState(null, "Paris", "My location", WeatherContent.Loading),
            WeatherState(null, "Paris", "My location", WeatherContent.Problem(R.string.problem_no_connection), hasFailed = true),
            WeatherState(null, "Victor Weather", null, WeatherContent.NeedsLocation),
        )
        var state by mutableStateOf(states.first())
        var dark by mutableStateOf(true)
        compose.setContent { AppTheme(dark) { WeatherScreen(state, {}, {}) } }
        for (theme in listOf(true, false)) for (next in states) {
            state = next
            dark = theme
            compose.assertTextsAreReadable("${next.content}, dark: $theme")
        }
    }

    @Test
    fun `no text is cut on a normal phone`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `no text is cut on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `no text is cut on the smallest phone in Chinese`() = checkTexts()

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `a screen reader reads the page in its order`() {
        listen(ApplicationProvider.getApplicationContext())
        show(loaded())
        val order = compose.readingOrder()
        val stops = listOf(
            "Paris", "My location · Updated 08:17", "7°", "Overcast · High 10°, low 6°", "Feels like 4° · 1° colder than yesterday",
            "Next 8 hours", "No rain in the next 8 hours", "Next 8 hours: 7 to 10 degrees",
            "16-day forecast", "Today: Overcast, chance of rain 8%, low 6°, high 10°",
            "Thursday, December 24: Overcast, chance of rain 0%, low 7°, high 11°", "Trend, Wednesday, December 30: Light rain, chance of rain 47%, low 4°, high 10°",
            "Wind, ", "Humidity, 82%", "UV index today", "Sunrise / sunset, 08:42 / 16:57", "Visibility, 36 km", "Pressure, 1024 hPa",
            "Data: Open-Meteo.com",
        )
        var last = -1
        for (stop in stops) {
            val position = order.withIndex().indexOfFirst { (index, text) -> index > last && text.startsWith(stop) }
            assertTrue("'$stop' does not come after '${order.getOrNull(last)}' in $order", position > last)
            last = position
        }
    }

    private companion object {
        const val LONGEST = "Thunderstorm with hail"
    }
}
