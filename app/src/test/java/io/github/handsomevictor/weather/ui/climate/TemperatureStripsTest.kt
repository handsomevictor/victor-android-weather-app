package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.domain.climate.AxisRange
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TemperatureStripsTest {
    @get:Rule
    val compose = createComposeRule()

    /** The same numbers beside every strip. @param half its width to each side of the middle. */
    private fun strip(half: Float) = Strip(0.5f - half, 0.5f, 0.5f + half, "71°", "74°", "78°", "strip")

    @Test
    fun `the numbers of a very short strip are complete, also with large letters`() {
        val groups = listOf(0.02f, 0.3f).map { StripGroup("", listOf(strip(it))) }
        val card = TemperatureCard(null, AxisRange(0.0, 1.0, listOf(0.0, 1.0)), listOf("", ""), groups)
        var ink = Color.Unspecified
        compose.setContent {
            AppTheme(dark = false) {
                CompositionLocalProvider(LocalDensity provides Density(2.75f, fontScale = 2f)) {
                    ink = AppTheme.colors.textSecondary
                    Box(Modifier.width(300.dp).background(AppTheme.colors.surface)) {
                        TemperatureStrips(card, listOf(PlaceKey("Paris", null)))
                    }
                }
            }
        }
        val map = compose.onNodeWithContentDescription("strip\nstrip").captureToImage().toPixelMap()
        fun Color.isInk() = abs(red - ink.red) < 0.15f && abs(green - ink.green) < 0.15f && abs(blue - ink.blue) < 0.15f
        // One block of rows for each strip. The much smaller ones are the edges of the bold number above it.
        val rows = (0 until map.height).map { y -> (0 until map.width).count { x -> map[x, y].isInk() } }
        val blocks = rows.joinToString(" ").split(Regex("( 0)+ ")).map { it.trim().split(" ").sumOf(String::toInt) }.filter { it > 500 }
        assertEquals("one block for each strip: $blocks", 2, blocks.size)
        val (short, wide) = blocks
        assertEquals("$blocks", 1.0, short / wide.toDouble(), 0.03)
    }
}
