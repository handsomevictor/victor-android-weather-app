package io.github.handsomevictor.weather.ui.climate

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.ui.LongNames
import io.github.handsomevictor.weather.ui.components.withNameParts
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The names above the charts of the year. They are drawn, so the tests that look for texts do not see them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the longest names fit above the charts on the smallest phone`() {
        lateinit var density: Density
        lateinit var fonts: FontFamily.Resolver
        lateinit var styles: ChartStyles
        compose.setContent {
            AppTheme(dark = true) {
                density = LocalDensity.current
                fonts = LocalFontFamilyResolver.current
                styles = MaterialTheme.typography.run { ChartStyles(axis = labelSmall, label = labelMedium, value = bodyMedium) }
            }
        }
        compose.waitForIdle()
        val texts = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        // 320 dp without the edges of the page and of the card.
        val room = 260f
        val climate = sampleClimate(mean = 12.0, swing = 9.0, rainy = 4)
        for (names in LongNames.english.chunked(3) + LongNames.chinese.chunked(3)) for (scale in listOf(1f, 1.3f, 2f)) {
            val keys = names.mapIndexed { slot, name -> PlaceKey(name, slot) }
            val year = climatePages(keys.map { it to climate }, Units(), texts).year
            val scaled = Density(density.density, scale)
            val measurer = TextMeasurer(fonts, scaled, LayoutDirection.Ltr, cacheSize = 0)
            for (chart in listOf(year.temperature, year.rain)) {
                val readout = Readout(chart, keys, room, scaled, measurer, styles)
                assertTrue("$names at $scale are ${readout.width} wide", readout.width <= room - 2 * Readout.PADDING + 1)
                for ((name, layout) in names zip readout.names.map { it!! }) {
                    val text = layout.layoutInput.text.text
                    assertEquals(name.withNameParts(), text)
                    for (line in 0 until layout.lineCount - 1) {
                        val end = text[layout.getLineEnd(line) - 1]
                        assertTrue("$name at $scale, line $line ends with '$end'", end == ' ' || end == '\u200b')
                    }
                    assertTrue("$name at $scale", layout.layoutInput.style.fontSize.value * scale >= styles.value.fontSize.value - 0.01f)
                }
            }
        }
    }
}
