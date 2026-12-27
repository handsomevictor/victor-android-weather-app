package io.github.handsomevictor.weather.ui.globe

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The rules of docs/08-globe.md and docs/05-design.md for the colours of the weather. */
@RunWith(RobolectricTestRunner::class)
class GlobeColorsTest {
    private val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private val themes = listOf(true, false).map { resources.globeColors(it) }
    private val scales = mapOf(
        GlobeLayer.Temperature to GlobeScale(-80.0, 55.0, isLogarithmic = false),
        GlobeLayer.Precipitation to GlobeScale(0.0, 50.0, isLogarithmic = true),
    )

    /** How bright a colour looks, from 0 to 100 (L* of CIELAB). */
    private fun Color.lightness() = luminance().let { if (it > 0.008856) 116 * it.toDouble().pow(1 / 3.0) - 16 else 903.3 * it }

    private fun contrast(a: Color, b: Color) = (max(a.luminance(), b.luminance()) + 0.05) / (min(a.luminance(), b.luminance()) + 0.05)

    private fun GlobeColors.ramp(layer: GlobeLayer) = ramp(layer, scales.getValue(layer))

    @Test
    fun `every stop of a ramp has its own value`() {
        for (colors in themes) {
            assertEquals(GlobeColors.TEMPERATURES.size, colors.temperature.size)
            assertEquals(GlobeColors.AMOUNTS.size, colors.precipitation.size)
            for (layer in GlobeLayer.entries) {
                val values = if (layer == GlobeLayer.Temperature) GlobeColors.TEMPERATURES else GlobeColors.AMOUNTS
                val stops = if (layer == GlobeLayer.Temperature) colors.temperature else colors.precipitation
                val ramp = colors.ramp(layer)
                val scale = scales.getValue(layer)
                values.zip(stops) { value, color -> assertEquals(color.toArgb(), ramp.colorAt(scale.shareOf(value)).toArgb()) }
                assertEquals(stops.first().toArgb(), ramp.colorAt(0.0).toArgb())
                assertEquals(stops.last().toArgb(), ramp.colorAt(1.0).toArgb())
            }
        }
    }

    /** So the order can also be seen without seeing all colours, and on a grey picture. */
    @Test
    fun `the brightness goes in one direction, by similar steps`() {
        for (colors in themes) {
            val steps = colors.temperature.map { it.lightness() }.zipWithNext { a, b -> b - a }
            assertTrue("$steps", steps.all { it > 1.5 })
            assertTrue("$steps", steps.max() < 3 * steps.min())
            for (ground in listOf(colors.sea, colors.land)) {
                val rain = colors.precipitation.map { it.compositeOver(ground).lightness() }.zipWithNext { a, b -> b - a }
                assertTrue("dark: ${colors.isDark} $rain", rain.all { if (colors.isDark) it > 3 else it < -3 })
            }
        }
    }

    @Test
    fun `no rain has no colour, and much rain hides the ground`() {
        for (colors in themes) {
            assertEquals(0f, colors.precipitation.first().alpha)
            assertEquals(1f, colors.precipitation.last().alpha)
            assertTrue(colors.temperature.all { it.alpha == 1f })
        }
    }

    @Test
    fun `the lines can be seen on every colour`() {
        for (colors in themes) {
            val grounds = listOf(colors.sea, colors.land)
            val weather = GlobeLayer.entries.flatMap { layer ->
                List(101) { colors.ramp(layer).colorAt(it / 100.0) }.flatMap { color -> grounds.map { color.compositeOver(it) } }
            }
            // A thin light edge around the line helps where the colour is in the middle between both.
            val worst = (grounds + weather).minOf {
                max(contrast(colors.line, it), contrast(colors.line, colors.halo.copy(alpha = 0.5f).compositeOver(it)))
            }
            assertTrue("dark: ${colors.isDark} $worst", worst >= 3)
        }
    }

    @Test
    fun `land and sea differ without any weather`() {
        for (colors in themes) assertTrue(abs(colors.land.lightness() - colors.sea.lightness()) > 7)
    }
}
