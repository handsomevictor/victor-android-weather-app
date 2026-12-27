package io.github.handsomevictor.weather.ui.settings

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.performSemanticsAction
import io.github.handsomevictor.weather.ui.fontScales
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

/** From the tap on a size to every text of the app. */
class FontSizeCardTest : SettingsTestBase() {
    @Test
    fun `a chosen size is used at once on the page itself, and still after a new start`() {
        open().use {
            option("Standard").assertIsSelected()
            assertEquals(setOf(1f), compose.fontScales())
            for ((name, scale) in listOf("Very large" to 1.3f, "Small" to 0.9f, "Large" to 1.15f)) {
                choose(name)
                assertEquals(name, setOf(scale), compose.fontScales())
            }
        }
        open().use {
            option("Large").assertIsSelected()
            assertEquals(setOf(1.15f), compose.fontScales())
        }
    }

    @Test
    fun `the font size of the phone still counts, and both together stay at 2`() {
        RuntimeEnvironment.setFontScale(1.15f)
        open().use {
            assertEquals(setOf(1.15f), compose.fontScales())
            choose("Large")
            assertEquals(setOf(1.15f * 1.15f), compose.fontScales())
        }
        RuntimeEnvironment.setFontScale(1.8f)
        open().use {
            // The labels of the tabs have a limit of their own.
            assertEquals(setOf(1.6f, 2f), compose.fontScales())
        }
    }

    /** The mark is new on the page in the same frame in which everything gets another height. */
    @Test
    fun `the mark is next to the chosen size at once`() {
        /** With more than the colour of the card at the end of the line. */
        fun isMarked(name: String): Boolean {
            val line = compose.onNode(isSelectable() and hasText(name)).captureToImage().toPixelMap()
            return (line.width * 3 / 4 until line.width).any { x -> line[x, line.height / 2] != line[line.width / 2, 1] }
        }
        open().use {
            val names = listOf("Small", "Standard", "Large", "Very large")
            option("Very large")
            for (name in names + "Small") {
                // Without a finger, because the light below it is a colour too.
                compose.onNode(isSelectable() and hasText(name)).performSemanticsAction(SemanticsActions.OnClick)
                compose.waitUntil(5_000) { compose.onAllNodes(isSelected() and hasText(name)).fetchSemanticsNodes().size == 1 }
                assertEquals(listOf(name), names.filter(::isMarked))
            }
        }
    }

    /** A page that jumps would take the options away from the finger, and the next tap would choose something else. */
    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `the options stay below the finger`() {
        open().use {
            fun top() = compose.onNode(isSelectable() and hasText("Large")).fetchSemanticsNode().positionInWindow.y
            option("Very large")
            val before = top()
            compose.mainClock.autoAdvance = false
            for ((name, scale) in listOf("Very large" to 1.3f, "Small" to 0.9f, "Standard" to 1f)) {
                compose.onNode(isSelectable() and hasText(name)).performSemanticsAction(SemanticsActions.OnClick)
                val frames = mutableListOf<Float>()
                while (scale !in compose.fontScales()) {
                    compose.mainClock.advanceTimeByFrame()
                    Thread.sleep(5)
                    frames += top()
                }
                repeat(5) { compose.mainClock.advanceTimeByFrame().also { frames += top() } }
                // Only the title of the card, which is above them, gets another height.
                assertTrue("$name: $before, $frames", frames.all { abs(it - before) <= 6 })
            }
        }
    }
}
