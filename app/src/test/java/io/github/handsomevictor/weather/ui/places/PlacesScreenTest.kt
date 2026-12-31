package io.github.handsomevictor.weather.ui.places

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The list of places under the finger, and the results of the search. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class PlacesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private fun item(key: Long, name: String, country: String) =
        PlaceItem(key, GridPoint.of(48.86, key.toDouble()), name, country = country, temperature = "$key°", condition = WeatherCondition.Overcast)

    private var items by mutableStateOf(
        listOf(item(HERE, "Paris", "France"), item(1, "Tokyo", "Japan"), item(2, "New York", "United States"), item(3, "Cairo", "Egypt")),
    )
    private val events = mutableListOf<String>()

    private fun show() = compose.setContent {
        AppTheme(dark = true) {
            PlacesList(
                items, onOpen = { events += "open $it" }, onDelete = { events += "delete ${it.key}" }, onMove = { key, to -> events += "move $key to $to" },
                mayFindPhone = false, onFindPhone = { events += "find" },
            )
        }
    }

    private fun row(name: String) = compose.onNodeWithText(name, substring = true)
    private fun top(name: String) = row(name).fetchSemanticsNode().positionInRoot.y
    private fun shown() = listOf("Tokyo", "New York", "Cairo").sortedBy(::top)

    @Test
    fun `a tap opens a place`() {
        show()
        row("Cairo").performClick()
        row("Paris").performClick()
        assertEquals(listOf("open 3", "open 0"), events)
    }

    @Test
    fun `without the place of the phone, a card offers to look for it`() {
        items = items.drop(1)
        show()
        row("Tap to allow").performClick()
        assertEquals(listOf("find"), events)
    }

    @Test
    fun `a long swipe to either side deletes a place, a short one does not, and the current location stays`() {
        show()
        row("Tokyo").performTouchInput { swipeLeft(startX = 300f, endX = 220f, durationMillis = 2_000) }
        row("Paris").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)
        row("Tokyo").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        row("Cairo").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(listOf("delete 1", "delete 3"), events)
    }

    /** Slowly to the left, by [part] of the row. A finger rolls back a little when it leaves the glass. */
    private fun swipeSlowly(name: String, part: Float) = row(name).performTouchInput {
        val start = centerRight.copy(x = right - 40f)
        val far = width * part + viewConfiguration.touchSlop
        down(start)
        for (step in 1..30) moveTo(start.copy(x = start.x - far * step / 30), 100)
        moveBy(Offset(density, 0f), 10)
        up()
    }

    @Test
    fun `a slow swipe deletes a place from the middle on, also when the finger rolls back a little`() {
        show()
        swipeSlowly("Tokyo", 0.45f)
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)
        swipeSlowly("Tokyo", 0.55f)
        compose.waitForIdle()
        assertEquals(listOf("delete 1"), events)
    }

    @Test
    fun `the handle moves a row, and the others make room at once`() {
        show()
        val step = top("New York") - top("Tokyo")
        row("Cairo").performTouchInput {
            down(centerRight.copy(x = right - 20f))
            repeat(20) { moveBy(Offset(0f, -step * 2 / 20)) }
        }
        compose.waitForIdle()
        assertEquals("nothing is saved yet", emptyList<String>(), events)
        row("Cairo").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("move 3 to 0"), events)
        assertEquals(listOf("Cairo", "Tokyo", "New York"), shown())
        // The database has saved it.
        items = listOf(items[0], items[3], items[1], items[2])
        compose.waitForIdle()
        assertEquals(listOf("Cairo", "Tokyo", "New York"), shown())
        // It was changed by somebody else.
        items = listOf(items[0], items[2], items[1], items[3])
        compose.waitForIdle()
        assertEquals(listOf("Tokyo", "Cairo", "New York"), shown())
        // Back to the order from before the first move.
        row("Cairo").performTouchInput {
            down(centerRight.copy(x = right - 20f))
            repeat(20) { moveBy(Offset(0f, step / 20)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("move 3 to 0", "move 3 to 2"), events)
        items = listOf(items[0], items[1], items[3], items[2])
        compose.waitForIdle()
        // Somebody else changes it back to the order from which the user has moved the row.
        items = listOf(items[0], items[1], items[3], items[2])
        compose.waitForIdle()
        assertEquals("a move that is done does not come back", listOf("Tokyo", "Cairo", "New York"), shown())
    }

    /** The first step is large on a phone that has much to do, and otherwise smaller than what counts as a movement. */
    private fun restOnTheHandle(first: Float) {
        show()
        val distance = (top("Tokyo") - top("New York")) * 2
        row("Cairo").performTouchInput {
            down(centerRight.copy(x = right - 20f))
            advanceEventTime(1_500)
            moveBy(Offset(0f, distance * first))
            repeat(5) { moveBy(Offset(0f, distance * (1 - first) / 5)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("move 3 to 0"), events)
    }

    @Test
    fun `a finger may rest on the handle before it moves the row slowly`() = restOnTheHandle(first = 0.02f)

    @Test
    fun `a finger may rest on the handle before it moves the row quickly`() = restOnTheHandle(first = 0.4f)

    @Test
    fun `a tap on the handle does not open the place`() {
        show()
        row("Cairo").performTouchInput { click(centerRight.copy(x = right - 20f)) }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a long press moves a row, too, and is not a tap`() {
        show()
        row("Tokyo").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `a screen reader has actions in the place of the gestures`() {
        show()
        fun actions(name: String) = row(name).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(emptyList<String>(), actions("Paris").map { it.label })
        assertEquals(listOf("Move down", "Delete"), actions("Tokyo").map { it.label })
        assertEquals(listOf("Move up", "Move down", "Delete"), actions("New York").map { it.label })
        assertEquals(listOf("Move up", "Delete"), actions("Cairo").map { it.label })
        actions("New York").forEach { assertTrue(it.action()) }
        assertEquals(listOf("move 2 to 0", "move 2 to 2", "delete 2"), events)
    }

    @Test
    fun `a single place has no handle and no way to move it`() {
        items = items.take(2)
        show()
        assertEquals(listOf("Delete"), row("Tokyo").fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label })
        row("Swipe a place").assertExists()
        row("change the order").assertDoesNotExist()
    }

    private val tokyo = FoundPlace("Tokyo", null, "Japan", "JP", null, GridPoint.of(35.69, 139.69))
    private val portland = FoundPlace("Portland", "Oregon", "United States", "US", null, GridPoint.of(45.52, -122.68))
    private val village = FoundPlace("Saint-Remy-en-Bouzemont-Saint-Genest-et-Isson", "Grand Est", "France", "FR", null, GridPoint.of(48.63, 4.65))
    private val results = SearchState("po", listOf(tokyo, portland, village), message = R.string.search_offline)

    @Composable
    private fun Results() = SearchResults(results, onChosen = { events += it.name }, isChosen = { it == tokyo })

    @Test
    fun `the results of the search`() {
        compose.setContent { AppTheme(dark = true) { Results() } }
        row("Oregon, United States").performClick()
        assertEquals(listOf("Portland"), events)
        assertEquals("already added", row("Tokyo").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        row("No connection. Only large cities can be found.").assertExists()
    }

    private var dark by mutableStateOf(true)
    private var fontScale by mutableStateOf(1f)
    private var showsResults by mutableStateOf(false)

    /** With names that are longer than the screen of the smallest phone. */
    private fun showLongNames() {
        items = items + item(4, "Saint-Remy-en-Bouzemont-Saint-Genest-et-Isson", "France").copy(region = "Grand Est", temperature = "-12°") +
            item(5, "维多利亚-加斯泰兹", "西班牙").copy(region = "巴斯克自治区") +
            item(6, "Boston", "United States").copy(region = "Massachusetts", temperature = "-12°")
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark) {
                    Box(Modifier.background(AppTheme.colors.background)) {
                        if (showsResults) Results() else PlacesList(items, onOpen = {}, onDelete = {}, onMove = { _, _ -> }, mayFindPhone = false, onFindPhone = {})
                    }
                }
            }
        }
    }

    private fun forEachLook(check: (String) -> Unit) {
        showLongNames()
        for (results in listOf(false, true)) {
            showsResults = results
            check(if (results) "results" else "places")
        }
    }

    private fun checkFit() = forEachLook { page ->
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            compose.assertPageFits("$page at $scale")
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `everything fits on the smallest phone`() = checkFit()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `everything fits on the smallest phone in Chinese`() = checkFit()

    @Test
    fun `everything is readable in both themes`() = forEachLook { page ->
        for (theme in listOf(true, false)) {
            dark = theme
            compose.assertTextsAreReadable("$page, dark: $theme")
        }
    }
}
