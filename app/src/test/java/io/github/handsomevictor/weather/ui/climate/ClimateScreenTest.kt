package io.github.handsomevictor.weather.ui.climate

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.HistoryDownload
import io.github.handsomevictor.weather.ui.LongNames
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class ClimateScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<WeatherApp>()
    private var state by mutableStateOf(loaded("Paris"))
    /** Most of the tests are about a month. */
    private var view by mutableStateOf(ClimateView(isYear = false))
    private val actions = ClimateActions(
        onMonth = { view = ClimateView(it, cameFromYear = view.isYear) },
        onYear = { view = ClimateView(view.month, isYear = true) },
    )

    /** Every place is somewhere else, because the page knows them by their position. */
    private fun chip(name: String, slot: Int?) =
        PlaceChip(samplePlace(name, GridPoint.of(48.8584 - (slot ?: 0), 2.2945)), PlaceKey(name, slot))

    /** @param names the places whose history is there. */
    private fun loaded(vararg names: String): ClimateState {
        val chips = names.mapIndexed { index, name -> chip(name, index.takeIf { names.size > 1 }) }
        val climates = names.indices.map { SAMPLES[it] }
        val pages = climatePages(chips.map { it.key } zip climates, Units(), app.resources)
        return ClimateState(chips, names.size < 3, emptyList(), pages, nextMonth = 1)
    }

    private fun loading(download: HistoryDownload = HistoryDownload.Running(2024, 1)): ClimateState {
        val chip = chip("Paris", null)
        return ClimateState(listOf(chip), true, listOf(downloadState(chip, download, app.resources)), null, nextMonth = 1)
    }

    private fun show(isDark: Boolean = true) = compose.setContent {
        AppTheme(dark = isDark) { Box(Modifier.background(AppTheme.colors.background)) { ClimateScreen(state, view, actions) } }
    }

    private fun withoutAnimations() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun page() = compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    private fun scrolled() = page().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    private fun temperatureChart() = compose.onNode(hasContentDescription("coldest around", substring = true))
    private fun picture() = compose.onRoot().captureToImage().toPixelMap().let { map ->
        IntArray(map.width * map.height) { map[it % map.width, it / map.width].toArgb() }
    }

    private fun scrollBy(pixels: Float) {
        page().fetchSemanticsNode().config[SemanticsActions.ScrollBy].action!!(0f, pixels)
        compose.waitForIdle()
    }

    @Test
    fun `another month is there in the next frame, also when someone taps quickly`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeByFrame()
        val months = state.pages!!.months
        // From April on, the row of months moves, and the next tap comes while it does.
        for (month in listOf(2, 3, 5, 4, 6, 5)) {
            val chip = compose.onNodeWithContentDescription(MONTHS_IN_ENGLISH[month - 1])
            chip.performClick()
            // One to notice the change, one to show it.
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            chip.assertIsSelected()
            compose.onNodeWithText(months[month - 1].temperature.sentence!!).assertExists()
            compose.onNodeWithText(months[month - 1].facts!!.rain!!.sentence).assertExists()
        }
        val before = compose.onNodeWithContentDescription("May").fetchSemanticsNode().boundsInRoot.center.x
        compose.mainClock.advanceTimeBy(2_000)
        val after = compose.onNodeWithContentDescription("May").fetchSemanticsNode().boundsInRoot.center.x
        assertTrue("the row was still moving: $before, $after", abs(before - after) > 1)
        assertEquals("it ends in the middle", middleOfMonths(), after, 6f)
    }

    /** The middle of the room beside the chip of the whole year. */
    private fun middleOfMonths(): Float {
        val year = compose.onNodeWithContentDescription("The whole year").fetchSemanticsNode().boundsInRoot
        return (year.right + 8 + compose.onRoot().fetchSemanticsNode().size.width) / 2
    }

    @Test
    fun `the chosen month is in view from the first frame on`() {
        compose.mainClock.autoAdvance = false
        view = ClimateView(month = 9)
        show()
        compose.mainClock.advanceTimeByFrame()
        val chip = compose.onNodeWithContentDescription("September").fetchSemanticsNode().boundsInRoot
        assertEquals(middleOfMonths(), chip.center.x, 6f)
    }

    @Test
    fun `the months stay at the top while the page scrolls below them`() {
        show()
        fun top() = compose.onNodeWithContentDescription("January").fetchSemanticsNode().boundsInRoot.top
        val before = top()
        assertTrue(before > 60)
        scrollBy(before - 20)
        assertEquals(20f, top(), 1f)
        scrollBy(500f)
        assertEquals(0f, top(), 1f)
        // Another month shows the same card. The whole year has others, so it starts with the first one.
        val before500 = scrolled()
        compose.onNodeWithContentDescription("February").performClick()
        compose.waitForIdle()
        assertEquals(0f, top(), 1f)
        assertEquals(before500, scrolled())
        compose.onNodeWithContentDescription("The whole year").performClick()
        compose.waitForIdle()
        assertEquals(0f, top(), 1f)
        val firstCard = compose.onNodeWithText("Mean temperature of the day").fetchSemanticsNode().boundsInRoot
        assertTrue("$firstCard", firstCard.top in 48f..90f)
    }

    @Test
    fun `a finger moves the line or the page, never both`() {
        state = loaded("Paris", "Rome")
        view = ClimateView(isYear = true)
        show()
        temperatureChart().performTouchInput { swipe(Offset(300f, 60f), Offset(100f, 70f)) }
        compose.waitForIdle()
        assertEquals("sideways", 0f, scrolled())
        assertTrue("no month was opened", view.isYear)

        temperatureChart().performTouchInput { swipe(Offset(200f, 120f), Offset(210f, -80f)) }
        compose.waitForIdle()
        assertTrue("up", scrolled() > 100)
        assertTrue("no month was opened", view.isYear)
    }

    /** Where the vertical line is, in pixels from the left edge of the chart. Null when there is none. */
    private fun lineAt(): Int? {
        val map = temperatureChart().captureToImage().toPixelMap()
        val line = Color(app.getColor(R.color.dark_text_secondary))
        // An edge of the line can cover only a part of a pixel.
        fun Color.isLine() = abs(red - line.red) + abs(green - line.green) + abs(blue - line.blue) < 0.7f
        // The line goes through the whole chart, behind a dot. Nothing else does.
        val rows = (10 until map.height - 40 step 7).toList()
        return (0 until map.width).firstOrNull { x -> rows.count { y -> map[x, y].isLine() } >= rows.size * 0.8 }
    }

    @Test
    fun `the line is below the finger in the same frame`() {
        view = ClimateView(isYear = true)
        show()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("nothing without a finger", null, lineAt())
        temperatureChart().performTouchInput { down(Offset(100f, 90f)) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = false
        for (x in listOf(130f, 180f, 260f, 340f, 90f)) {
            temperatureChart().performTouchInput { moveTo(Offset(x, 90f)) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(x, lineAt()!!.toFloat(), 2f)
        }
        temperatureChart().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("gone with the finger", null, lineAt())
        assertTrue(view.isYear)
    }

    @Test
    fun `a finger that goes sideways has its line at once, and one that scrolls the page has none`() {
        view = ClimateView(isYear = true)
        show()
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = false
        temperatureChart().performTouchInput { down(Offset(100f, 90f)) }
        temperatureChart().performTouchInput { moveTo(Offset(106f, 91f)) }
        // Sooner than for a finger that rests.
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        assertEquals(106f, lineAt()!!.toFloat(), 2f)
        // Far enough that it is no tap.
        temperatureChart().performTouchInput { moveTo(Offset(140f, 91f)) }
        temperatureChart().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)

        temperatureChart().performTouchInput { down(Offset(200f, 150f)) }
        for (y in 1..12) {
            temperatureChart().performTouchInput { moveBy(Offset(0.5f, -6f)) }
            compose.mainClock.advanceTimeByFrame()
            assertEquals("after ${y * 6} pixels", null, lineAt())
        }
        assertTrue("the page has moved", scrolled() > 30)
        temperatureChart().performTouchInput { up() }
    }

    @Test
    fun `a swipe that is too quick for any movement in between is no tap`() {
        view = ClimateView(isYear = true)
        show()
        temperatureChart().performTouchInput {
            down(Offset(200f, 60f))
            updatePointerTo(0, Offset(200f, 160f))
            up()
        }
        assertTrue(view.isYear)
    }

    @Test
    fun `a tap on the chart opens the month below the finger`() {
        view = ClimateView(isYear = true)
        show()
        // The plot starts after the numbers. The middle of its right half is in October.
        val width = temperatureChart().fetchSemanticsNode().size.width
        temperatureChart().performTouchInput { click(Offset(width * 0.785f, 90f)) }
        assertEquals(ClimateView(month = 9, cameFromYear = true), view.copy(month = 9))
        assertTrue("month ${view.month}", view.month in 9..10)
    }

    @Test
    fun `a screen reader goes from month to month and can open one`() {
        state = loaded("Paris", "Rome")
        view = ClimateView(isYear = true)
        show()
        fun said() = temperatureChart().fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertTrue(said(), said().startsWith("January: Paris "))
        temperatureChart().performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.waitForIdle()
        assertTrue(said(), said().startsWith("July: Paris ") && ", Rome " in said())
        val open = temperatureChart().fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals("Open July", open.label)
        temperatureChart().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(7, view.month)
        assertFalse(view.isYear)
    }

    @Test
    fun `everything that can be tapped has a name and is large enough`() {
        state = loaded("Paris", "Rome", "Tromsø").copy(downloads = loading().downloads)
        show()
        val smallest = with(compose.density) { 48.dp.toPx() } - 0.5f
        for (isYear in listOf(false, true)) {
            view = ClimateView(isYear = isYear)
            compose.waitForIdle()
            val buttons = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            assertTrue(buttons.size >= 13 + 6 + 1)
            for (button in buttons) {
                val name = button.config.getOrNull(SemanticsProperties.ContentDescription)?.single()
                    ?: button.config.getOrNull(SemanticsProperties.Text)?.single()?.text
                assertTrue("$name", !name.isNullOrBlank())
                assertTrue("$name: ${button.size}", button.size.width >= smallest && button.size.height >= smallest)
            }
        }
        compose.onNodeWithContentDescription("Remove Rome").assertExists()
        // There is no room for a fourth place.
        compose.onNodeWithContentDescription("Add a place to compare").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun `below the download of another place, the cards say whose numbers they have`() {
        val both = loaded("Paris", "Cairo")
        val downloads = listOf(downloadState(both.places[1], HistoryDownload.Failed(FailureReason.NoConnection, 0), app.resources))
        val pages = climatePages(listOf(both.places[0].key to SAMPLES[0]), Units(), app.resources)
        state = both.copy(downloads = downloads, pages = pages)
        show()
        compose.onNodeWithText("Days are usually", substring = true).assertDoesNotExist()
        // For the temperature, in the table, for every single year, and for the best and the worst one.
        assertEquals(4, compose.onAllNodesWithText("Paris").fetchSemanticsNodes().size)
        view = ClimateView(isYear = true)
        compose.waitForIdle()
        assertEquals("in the table", 1, compose.onAllNodesWithText("Paris").fetchSemanticsNodes().size)
        compose.onNodeWithText("Add one or two more places to compare them over the year.").assertDoesNotExist()
        // Above the charts, with the mark of its line and then with the one of its bars.
        for (chart in listOf("coldest around", "driest month")) {
            val name = legend(compose.onNode(hasContentDescription(chart, substring = true)))
            assertTrue("$chart: ${name.size}", name.size > 20)
        }
    }

    /** The pixels above a chart with the colour of the first place. */
    private fun legend(chart: SemanticsNodeInteraction): List<Pair<Int, Int>> {
        val map = compose.onRoot().captureToImage().toPixelMap()
        val area = chart.fetchSemanticsNode().boundsInRoot
        val color = Color(app.getColor(R.color.dark_climate_first))
        return (area.top.toInt() - 60 until area.top.toInt()).flatMap { y -> (area.left.toInt()..area.right.toInt()).map { it to y } }
            .filter { (x, y) -> map[x, y] == color }
    }

    @Test
    fun `a place that another page asks for starts at the top, and the way back to the page does not`() {
        var isOnScreen by mutableStateOf(true)
        compose.setContent {
            // What the tabs do with the pages that are not on the screen.
            val pages = rememberSaveableStateHolder()
            AppTheme(dark = true) { if (isOnScreen) pages.SaveableStateProvider("climate") { ClimateScreen(state, view, actions) } }
        }
        fun leave(meanwhile: () -> Unit = {}) {
            isOnScreen = false
            compose.waitForIdle()
            meanwhile()
            isOnScreen = true
            compose.waitForIdle()
        }
        scrollBy(400f)
        leave()
        assertEquals(400f, scrolled(), 1f)
        leave { view = ClimateView(isYear = false, visit = 1) }
        assertEquals(0f, scrolled())
        compose.onNodeWithText("Trip Climate").assertIsDisplayed()
        scrollBy(300f)
        leave()
        assertEquals(300f, scrolled(), 1f)
        // Also when the page is on the screen.
        view = ClimateView(isYear = false, visit = 2)
        compose.waitForIdle()
        assertEquals(0f, scrolled())
        // The months know where they have to stop.
        scrollBy(400f)
        assertEquals(0f, compose.onNodeWithContentDescription("January").fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    /** How a bar looks from its top to its bottom, along its middle: how much of it is painted, and in how many pieces. */
    private data class BarLook(val painted: Double, val pieces: Int)

    private fun look(map: PixelMap, color: Color, area: IntRect): BarLook {
        val rows = (area.top until area.bottom).toList()
        val columns = (area.left until area.right).toList()
        // The tallest bar has the column with the longest way between its first and its last pixel. Then the middle of that bar.
        fun ends(x: Int) = rows.filter { map[x, it] == color }.let { its -> if (its.isEmpty()) null else its.first()..its.last() }
        val tallest = columns.maxOf { x -> ends(x)?.run { last - first } ?: 0 }
        val its = columns.dropWhile { x -> (ends(x)?.run { last - first } ?: 0) < tallest - 3 }.takeWhile { x -> ends(x) != null }
        val (middle, bar) = its[its.size / 2].let { it to ends(it)!! }
        val painted = bar.map { map[middle, it] == color }
        return BarLook(painted.count { it } / painted.size.toDouble(), painted.zipWithNext().count { (one, next) -> one && !next } + 1)
    }

    private fun checkBars(isDark: Boolean) {
        state = loaded("Paris", "Rome", "Tromsø")
        view = ClimateView(isYear = true)
        show(isDark)
        compose.waitForIdle()
        val theme = if (isDark) DARK_PLACES else LIGHT_PLACES
        val map = compose.onRoot().captureToImage().toPixelMap()
        val chart = compose.onNode(hasContentDescription("driest month", substring = true)).fetchSemanticsNode().boundsInRoot.roundToIntRect()
        val top = chart.top - with(compose.density) { 85.dp.roundToPx() }
        val marks = IntRect(chart.left, top, chart.left + chart.width / 12, chart.top)
        for ((where, area) in listOf("chart" to chart, "legend" to marks)) {
            val (filled, striped, hollow) = theme.map { look(map, Color(app.getColor(it)), area) }
            assertTrue("$where: filled $filled", filled.painted > 0.97)
            assertTrue("$where: striped $striped", striped.painted in 0.4..0.8 && striped.pieces >= 3)
            assertTrue("$where: hollow $hollow", hollow.painted < 0.45 && hollow.pieces == 2)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp-420dpi")
    fun `the bars of the places differ in more than their colour, and the names have the same bars`() = checkBars(isDark = true)

    @Test
    @Config(qualifiers = "w320dp-h1600dp-420dpi")
    fun `the bars also differ on the smallest phone in the light theme`() = checkBars(isDark = false)

    @Test
    fun `the note is at the end of every page`() {
        show()
        val states = listOf(
            loaded("Paris"), loaded("Paris", "Rome"), loading(), loading(HistoryDownload.Stopped(1)),
            loading(HistoryDownload.Failed(FailureReason.NoConnection, 0)), ClimateState(emptyList(), false, emptyList(), null, 1),
        )
        for (next in states) for (isYear in listOf(false, true)) {
            state = next
            view = ClimateView(isYear = isYear)
            compose.waitForIdle()
            scrollBy(10_000f)
            val note = compose.onNodeWithText("Climate statistics, not a forecast.", substring = true).fetchSemanticsNode()
            val height = compose.onRoot().fetchSemanticsNode().size.height
            assertTrue("nothing comes after it", note.boundsInRoot.bottom > height - 40 || scrolled() == 0f)
            assertTrue("it is on the screen", note.boundsInRoot.bottom <= height)
            scrollBy(-10_000f)
        }
    }

    @Test
    fun `a stopped or failed download says so and can go on`() {
        var loads = 0
        state = loading(HistoryDownload.Failed(FailureReason.NoConnection, 1))
        compose.setContent { AppTheme(dark = true) { ClimateScreen(state, view, ClimateActions(onLoad = { loads++ })) } }
        compose.onNodeWithText("There is no internet connection.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        state = loading(HistoryDownload.Stopped(2))
        compose.onNodeWithText("The download was cancelled. 2 of 3 years are there.").assertExists()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(2, loads)
        state = loading()
        compose.onNodeWithText("Downloading the data of 2024, 2/3").assertExists()
        compose.onNodeWithText("Cancel").assertExists()
    }

    @Test
    fun `without animations everything changes in one frame`() {
        withoutAnimations()
        compose.mainClock.autoAdvance = false
        state = loading()
        show()
        compose.mainClock.advanceTimeBy(300)
        val changes = listOf<() -> Unit>(
            { state = loaded("Paris") },
            { view = ClimateView(month = 7) },
            { view = ClimateView(isYear = true) },
            { state = loaded("Paris", "Rome", "Tromsø") },
            { view = ClimateView(month = 2, cameFromYear = true) },
            { state = loaded("Paris", "Rome").copy(downloads = loading().downloads) },
            { state = loaded("Paris", "Rome") },
        )
        changes.forEachIndexed { index, change ->
            val pictures = mutableListOf(picture())
            change()
            repeat(12) {
                compose.mainClock.advanceTimeByFrame()
                picture().let { if (!it.contentEquals(pictures.last())) pictures += it }
            }
            compose.mainClock.advanceTimeBy(2_000)
            picture().let { if (!it.contentEquals(pictures.last())) pictures += it }
            assertEquals("change $index: ${differences(pictures)}", 2, pictures.size)
        }
    }

    /** Where each picture is not like the one before, to find out what moves. */
    private fun differences(pictures: List<IntArray>): String {
        val width = compose.onRoot().fetchSemanticsNode().size.width
        return pictures.zipWithNext { before, after ->
            val other = before.indices.filter { before[it] != after[it] }
            "x ${other.minOf { it % width }}..${other.maxOf { it % width }}, y ${other.min() / width}..${other.max() / width}"
        }.joinToString()
    }

    @Test
    fun `with animations the new cards move in when they replace the skeleton`() {
        compose.mainClock.autoAdvance = false
        state = loading()
        show()
        compose.mainClock.advanceTimeBy(300)
        state = loaded("Paris")
        val rain = compose.onAllNodesWithText("Rain or snow on", substring = true)
        compose.mainClock.advanceTimeUntil { rain.fetchSemanticsNodes().isNotEmpty() }
        fun top() = compose.onNodeWithText("Wind").fetchSemanticsNode().positionInRoot.y
        val first = top()
        compose.mainClock.advanceTimeBy(3_000)
        assertTrue("$first, ${top()}", first > top() + 5)
    }

    /** The charts and the table are measured by hand, and must not keep what they have measured before. */
    @Test
    @Config(qualifiers = "w411dp-h2500dp")
    fun `an open page with a new font size looks like one that is opened with it`() {
        var size by mutableStateOf(FontSize.Standard)
        var visit by mutableIntStateOf(0)
        state = loaded("Paris", "Reykjavik")
        compose.setContent {
            WithFontSize(size) { AppTheme(dark = true) { key(visit) { ClimateScreen(state, view, actions) } } }
        }
        for (isYear in listOf(false, true)) {
            size = FontSize.Standard
            view = ClimateView(isYear = isYear)
            var last = picture()
            for (next in listOf(FontSize.VeryLarge, FontSize.Small)) {
                size = next
                val changed = picture()
                visit++
                assertArrayEquals("$next, year $isYear", picture(), changed)
                assertFalse("$next, year $isYear has changed nothing", changed.contentEquals(last))
                last = changed
            }
        }
    }

    /** In both languages, from a normal phone to the smallest one, and with the largest fonts. */
    private fun checkTexts() {
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) { ClimateScreen(state, view, actions) }
            }
        }
        val states = listOf(
            loaded("Saint-Paul-Trois-Châteaux"), loaded("Saint-Paul-Trois-Châteaux", "Reykjavik", "Longyearbyen"),
            loading(HistoryDownload.Failed(FailureReason.Paused, 1)), loading(HistoryDownload.Stopped(1)),
        )
        for (next in states) for (isYear in listOf(false, true)) for (scale in listOf(1f, 1.3f, 2f)) {
            state = next
            view = ClimateView(isYear = isYear)
            fontScale = scale
            compose.assertPageFits("${next.places.size} places, year $isYear, at $scale")
            checkOverlaps(scale)
        }
    }

    /** On the smallest phone, alone and side by side, also while one of them is loading. */
    private fun checkNames(names: List<String>) {
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) { ClimateScreen(state, view, actions) }
            }
        }
        // The years of the first place are other ones, so that the note below the cards names every place.
        val climates = listOf(SAMPLES[0].copy(years = sampleYears.drop(1))) + SAMPLES.drop(1)
        for (its in names.chunked(3) + listOf(names.take(1))) {
            val ready = loaded(*its.toTypedArray()).let { state ->
                state.copy(pages = climatePages(state.places.map { it.key } zip climates, Units(), app.resources))
            }
            val waiting = ready.copy(downloads = ready.places.map { downloadState(it, HistoryDownload.Running(2024, 1), app.resources) })
            for (next in listOf(ready, waiting)) for (isYear in listOf(false, true)) for (scale in listOf(1.3f, 2f)) {
                state = next
                view = ClimateView(isYear = isYear)
                fontScale = scale
                val where = "${next.downloads.size} downloads, year $isYear, at $scale"
                compose.assertPageFits(where)
                checkOverlaps(scale)
                // The names are inside of the cards. All of the page is 320 dp wide.
                val edge = with(compose.density) { (320.dp - Dimens.pagePadding - Dimens.cardPadding).toPx() } + 1
                for (name in its) for (node in compose.onAllNodesWithText(name, useUnmergedTree = true).fetchSemanticsNodes()) {
                    val right = node.positionInRoot.x + node.layout().size.width
                    assertTrue("$where: $name ends at $right", right <= edge)
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    fun `the longest names of the list fit on the smallest phone`() = checkNames(LongNames.english)

    @Test
    @Config(qualifiers = "zh-w320dp-h800dp")
    fun `the longest Chinese names of the list fit on the smallest phone`() = checkNames(LongNames.chinese)

    /** How much of its own colour a chip has above and below the letters of the name. In dp. */
    private fun roomInChip(name: String): Pair<Float, Float> {
        val chip = compose.onNodeWithContentDescription("Another place instead of $name").fetchSemanticsNode().boundsInRoot.roundToIntRect()
        val map = compose.onRoot().captureToImage().toPixelMap()
        val surface = Color(app.getColor(R.color.dark_surface))
        // Without the mark of the place before the name, and without the round corners.
        val columns = chip.left + chip.width / 2 until chip.right - 8
        val rows = (chip.top until chip.bottom).filter { y -> columns.any { map[it, y] == surface } }
        val letters = rows.filter { y -> columns.any { map[it, y].luminance() > 0.5f } }
        return with(compose.density) { (letters.first() - rows.first()).toDp().value to (rows.last() - letters.last()).toDp().value }
    }

    private fun checkChips(scale: Float) {
        val long = LongNames.english.first()
        state = loaded(long, "Rome")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AppTheme(dark = true) { Box(Modifier.background(AppTheme.colors.background)) { ClimateScreen(state, view, actions) } }
            }
        }
        for (name in listOf(long, "Rome")) {
            val (above, below) = roomInChip(name)
            assertTrue("$name at $scale: $above above, $below below", above >= 8 && below >= 8)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h1200dp-420dpi")
    fun `a name of three lines has room inside of its chip`() = checkChips(1.3f)

    @Test
    @Config(qualifiers = "w320dp-h1200dp-420dpi")
    fun `a long name also has room with the largest letters`() = checkChips(2f)

    @Test
    @Config(qualifiers = "w320dp-h1200dp-420dpi")
    fun `a chip with one line is as high as a finger needs, and not higher`() {
        show()
        val chip = compose.onNodeWithContentDescription("Another place instead of Paris").fetchSemanticsNode()
        assertEquals(48f, with(compose.density) { chip.size.height.toDp().value }, 0.5f)
    }

    /** No text is on top of another one. The months are above the page on purpose, and the page is at its top here. */
    private fun checkOverlaps(scale: Float) {
        val hasLayout = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val bounds = compose.onAllNodes(hasLayout, useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.layout().layoutInput.text.text to it.boundsInRoot }.filter { (_, its) -> its.width > 0 && its.height > 0 }
        assertTrue(bounds.size > 5)
        for ((i, first) in bounds.withIndex()) for (second in bounds.drop(i + 1)) {
            val common = first.second.intersect(second.second)
            assertTrue("\"${first.first}\" is on top of \"${second.first}\" at $scale", common.width <= 1 || common.height <= 1)
        }
    }

    private fun SemanticsNode.layout(): TextLayoutResult =
        mutableListOf<TextLayoutResult>().also { config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(it) }.single()

    /** The screen is so high that the whole page is on it. */
    private fun checkContrast(isDark: Boolean) {
        show(isDark)
        val states = listOf(loaded("Paris"), loaded("Paris", "Rome", "Tromsø"), loading(HistoryDownload.Stopped(1)))
        for (next in states) for (isYear in listOf(false, true)) {
            state = next
            view = ClimateView(isYear = isYear)
            compose.mainClock.advanceTimeBy(1_000)
            assertTrue(page().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() == 0f)
            compose.assertTextsAreReadable("${next.places.size} places, year $isYear, dark $isDark")
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `every text is easy to read in the dark theme`() = checkContrast(isDark = true)

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `every text is easy to read in the light theme`() = checkContrast(isDark = false)

    @Test
    fun `no text is cut on a normal phone`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `no text is cut on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `no text is cut on the smallest phone in Chinese`() = checkTexts()

    private companion object {
        val DARK_PLACES = listOf(R.color.dark_climate_first, R.color.dark_climate_second, R.color.dark_climate_third)
        val LIGHT_PLACES = listOf(R.color.light_climate_first, R.color.light_climate_second, R.color.light_climate_third)
        val SAMPLES = listOf(
            sampleClimate(mean = 12.0, swing = 9.0, rainy = 4), sampleClimate(mean = 26.0, swing = 3.0, rainy = 2, isSouth = true),
            sampleClimate(mean = 0.0, swing = 13.0, rainy = 6, hasSnow = true),
        )
        val MONTHS_IN_ENGLISH = listOf(
            "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
        )
    }
}
