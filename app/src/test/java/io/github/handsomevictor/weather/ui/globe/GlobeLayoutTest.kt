package io.github.handsomevictor.weather.ui.globe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** The place of the globe while the card below it changes. One dp is one pixel here. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h800dp")
class GlobeLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    /** What the card is like. Null while the sheet stands in its place. */
    private data class Card(val height: Int, val isShort: Boolean = false)

    private val tall = Card(200)
    private val short = Card(60, isShort = true)

    private var card by mutableStateOf<Card?>(tall)
    private var reduceMotion by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)

    /** Another number is a page that is opened again. */
    private var visit by mutableStateOf(0)
    private val windows = mutableListOf<GlobeWindow>()
    private var measurements = 0
    private lateinit var room: GlobeRoom

    private fun show(first: Card?) {
        card = first
        compose.setContent {
            AppTheme(dark = true) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion, LocalDensity provides Density(1f, fontScale)) {
                    key(visit) { Layout() }
                }
            }
        }
        compose.waitForIdle()
    }

    @Composable
    private fun Layout() {
        val card = card
        room = rememberGlobeRoom()
        GlobeLayout(
            onWindow = { windows += it },
            globe = { Box(Modifier.fillMaxSize()) },
            layers = { Box(Modifier.size(300.dp, 48.dp)) },
            card = { if (card != null) Box(Modifier.fillMaxWidth().height(card.height.dp).testTag("card")) },
            corner = { Box(Modifier.size(48.dp).testTag("corner")) },
            isCardShort = card?.isShort == true,
            Modifier.layout { measurable, constraints ->
                measurements++
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
            room,
        )
    }

    private fun place() = compose.runOnIdle { windows.last() }

    /** Where the globe is when the page is opened with this [card]. */
    private fun placeWhenOpened(card: Card?): GlobeWindow {
        this.card = card
        visit++
        return place()
    }

    private fun cornerBottom() = compose.onNodeWithTag("corner").fetchSemanticsNode().boundsInRoot.bottom.toDouble()

    /** From now on, the time only goes on with [nextFrame]. */
    private fun stopTheTime(change: () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.runOnIdle(change)
        compose.waitForIdle()
    }

    private fun nextFrame(): GlobeWindow {
        compose.mainClock.advanceTimeByFrame()
        return place()
    }

    /** Changes the card, and returns where the globe is in each frame until it stands still. The first one has the new card. */
    private fun framesAfter(new: Card): List<GlobeWindow> {
        stopTheTime { card = new }
        val frames = List(90) {
            nextFrame().also { assertEquals(new.height, compose.onNodeWithTag("card").fetchSemanticsNode().size.height) }
        }
        compose.mainClock.autoAdvance = true
        return frames
    }

    @Test
    fun `without weather, the globe is where it is when the page is opened again`() {
        show(tall)
        val above = place()
        card = short
        val after = place()
        assertEquals(above.centerY + 70, after.centerY, 0.01)
        assertEquals(placeWhenOpened(short), after)
    }

    @Test
    fun `when the weather comes after all, the globe is where it is when the page is opened again`() {
        show(short)
        card = tall
        val after = place()
        assertEquals(placeWhenOpened(tall), after)
        assertNotEquals(placeWhenOpened(short), after)
    }

    @Test
    fun `the globe glides to its new place, and the button with it`() {
        show(tall)
        for (new in listOf(short, tall)) {
            val start = place()
            val gap = cornerBottom() - start.centerY
            val frames = framesAfter(new)
            val way = frames.last().centerY - start.centerY
            assertEquals(70.0, abs(way), 0.01)
            val steps = (listOf(start) + frames).zipWithNext { a, b -> b.centerY - a.centerY }
            assertTrue("$steps", steps.all { abs(it) < 10 })
            assertTrue("$steps", steps.count { abs(it) > 0.1 } > 10)
            // The free room ends 70 pixels further from its middle.
            assertEquals(gap + way, cornerBottom() - frames.last().centerY, 1.0)
        }
    }

    @Test
    fun `while the globe glides, nothing is composed or measured`() {
        show(tall)
        fun compositions() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        stopTheTime { card = short }
        val first = List(3) { nextFrame() }.last()
        val (composed, measured) = compositions() to measurements
        val later = List(5) { nextFrame() }.last()
        assertTrue("$first $later", later.centerY > first.centerY + 5)
        assertEquals(composed to measured, compositions() to measurements)
    }

    @Test
    fun `without animations the globe has its new place in the same frame as the card`() {
        reduceMotion = true
        show(tall)
        for (new in listOf(short, tall)) {
            val before = place()
            val frames = framesAfter(new)
            assertNotEquals(before, frames.first())
            assertEquals(setOf(frames.last()), frames.toSet())
        }
    }

    @Test
    fun `the weather comes while the globe still glides`() {
        show(tall)
        val above = place()
        stopTheTime { card = short }
        val turning = List(8) { nextFrame() }.last()
        assertTrue("$turning", turning.centerY > above.centerY + 5)
        val frames = framesAfter(tall)
        assertEquals(turning.centerY, frames.first().centerY, 10.0)
        assertEquals(above, frames.last())
    }

    @Test
    fun `a sentence that is not needed any more moves nothing`() {
        show(tall)
        val before = place()
        windows.clear()
        card = tall.copy(height = 170)
        compose.waitForIdle()
        card = null
        compose.waitForIdle()
        card = tall
        compose.waitForIdle()
        assertEquals(setOf(before), windows.toSet())
    }

    @Test
    fun `a problem that comes while the sheet is open counts when the card is back`() {
        show(tall)
        val above = place()
        card = null
        assertEquals(above, place())
        card = short
        val after = place()
        assertEquals(placeWhenOpened(short), after)
    }

    @Test
    fun `without weather, the globe makes room for the sheet and comes back`() {
        show(short)
        val before = place()
        val top = 500.0
        assertTrue("$before", before.centerY + before.radius > top)
        stopTheTime { room.leaveToSheet(top.toFloat()) }
        val measured = measurements
        val rest = compose.runOnIdle { room.windowAtRest!! }
        val frames = List(90) { nextFrame() }
        val ways = (listOf(before) + frames).zipWithNext { a, b -> a.centerY - b.centerY }
        assertTrue("$ways", ways.all { abs(it) < 15 } && ways.count { it > 0.1 } > 10)
        assertEquals(rest, frames.last())
        assertEquals(measured, measurements)
        assertTrue("$rest", rest.centerY + rest.radius < top)
        // The card has gone, and the sheet becomes a little lower: nothing moves.
        compose.mainClock.autoAdvance = true
        card = null
        compose.runOnIdle { room.leaveToSheet(530f) }
        assertEquals(rest, place())
        compose.runOnIdle { room.leaveToSheet(null) }
        card = short
        assertEquals(before, place())
    }

    @Test
    fun `with the weather there is room for the sheet already`() {
        show(tall)
        val before = place()
        windows.clear()
        compose.runOnIdle { room.leaveToSheet(560f) }
        card = null
        compose.runOnIdle { room.leaveToSheet(null) }
        card = tall
        compose.waitForIdle()
        assertEquals(setOf(before), windows.toSet())
    }

    @Test
    fun `without animations the globe makes room for the sheet in one step`() {
        reduceMotion = true
        show(short)
        val before = place()
        stopTheTime { room.leaveToSheet(500f) }
        val frames = List(10) { nextFrame() }
        assertNotEquals(before, frames.first())
        assertEquals(setOf(frames.last()), frames.toSet())
    }

    @Test
    fun `a page that begins with an open sheet has room for it, and for the card afterwards`() {
        show(null)
        compose.runOnIdle { room.leaveToSheet(500f) }
        val open = place()
        assertTrue("$open", open.centerY + open.radius < 500)
        compose.runOnIdle { room.leaveToSheet(null) }
        card = tall
        val after = place()
        assertEquals(placeWhenOpened(tall), after)
    }

    @Test
    fun `another size of the font glides nowhere`() {
        show(tall)
        val before = place()
        stopTheTime {
            fontScale = 1.5f
            card = tall.copy(height = 260)
        }
        val after = nextFrame()
        assertNotEquals(before, after)
        repeat(60) { assertEquals(after, nextFrame()) }
    }
}
