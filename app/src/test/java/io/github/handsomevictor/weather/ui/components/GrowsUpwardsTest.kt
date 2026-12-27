package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h568dp")
class GrowsUpwardsTest {
    @get:Rule
    val compose = createComposeRule()

    private val scroll = ScrollState(0)
    private var fontScale by mutableStateOf(1f)
    private val upperPart = UpperPart()
    private var measured = 0

    private fun show() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                val counting = Modifier.layout { measurable, constraints ->
                    measured++
                    measurable.measure(constraints).run { layout(width, height) { place(0, 0) } }
                }
                Column(counting.growsUpwards(upperPart, scroll).verticalScroll(scroll)) {
                    Column(Modifier.isUpperPart(upperPart)) { repeat(40) { Text("Above $it") } }
                    Text("Card")
                    repeat(5) { Text("Below $it") }
                    Spacer(Modifier.height(100.dp))
                }
            }
        }
        compose.waitForIdle()
    }

    private fun top() = compose.onNodeWithText("Card").fetchSemanticsNode().positionInRoot.y

    @Test
    fun `the card stays where it is, also at the end of the page`() {
        show()
        // At the end, the page has to become longer before it can scroll any further.
        for (from in listOf(scroll.maxValue - 90, scroll.maxValue)) {
            compose.runOnIdle { scroll.dispatchRawDelta((from - scroll.value).toFloat()) }
            val (before, page) = top() to scroll.maxValue
            for (next in listOf(2f, 1f)) {
                fontScale = next
                assertEquals("at $next", before, top(), 1f)
                if (next == 2f) assertTrue(scroll.maxValue > page + 400)
            }
        }
    }

    @Test
    fun `scrolling does not measure the page again`() {
        show()
        fun scrollABit() {
            compose.runOnIdle { scroll.dispatchRawDelta(20f) }
            compose.waitForIdle()
        }
        val before = measured
        repeat(10) { scrollABit() }
        assertEquals(200, scroll.value)
        assertEquals(before, measured)
        fontScale = 1.3f
        // Once more after a new size.
        scrollABit()
        val after = measured
        repeat(10) { scrollABit() }
        assertEquals(after, measured)
    }
}
