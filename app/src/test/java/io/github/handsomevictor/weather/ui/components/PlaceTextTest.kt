package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.ui.LongNames
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.theme.AppTheme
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
class PlaceTextTest {
    @get:Rule
    val compose = createComposeRule()

    /** "|" where a line may end, "+" for the invisible character between two letters that stay together. */
    private fun shown(name: String) = name.withNameParts().replace('\u200b', '|').replace('\u2060', '+')

    @Test
    fun `a line only ends between two parts of a name`() {
        assertEquals("Aix-|en-|Provence", shown("Aix-en-Provence"))
        assertEquals("Londonderry/|Derry", shown("Londonderry/Derry"))
        assertEquals("Amundsen–|Scott South Pole Station", shown("Amundsen–Scott South Pole Station"))
        assertEquals("里+约+热+内+卢", shown("里约热内卢"))
        assertEquals("a long one has more than one part", "科+蒙+丹|特|路|易|斯|彼|德|拉|布+埃+纳", shown("科蒙丹特路易斯彼德拉布埃纳"))
        assertEquals("圣+克+里|斯|托+瓦+尔-|德+拉+斯+卡+萨+斯", shown("圣克里斯托瓦尔-德拉斯卡萨斯"))
        assertEquals(listOf("Rio", "de", "Janeiro"), "Rio de Janeiro".asNameParts())
    }

    @Test
    @Config(qualifiers = "w800dp-h4000dp")
    fun `the longest names fit into the narrowest room, and are as large as possible`() {
        var scale by mutableStateOf(1f)
        // The last one needs smaller letters because of a word in its middle.
        val english = LongNames.english + "Little Thiruvananthapuram by the Sea"
        var names by mutableStateOf(english)
        // The chip of a place on a phone of 320 dp.
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AppTheme(dark = true) {
                    Column(Modifier.width(184.dp)) { for (name in names) PlaceText(name, MaterialTheme.typography.labelLarge) }
                }
            }
        }
        for (its in listOf(english, LongNames.chinese)) for (next in listOf(1f, 1.3f, 2f)) {
            names = its
            scale = next
            compose.assertPageFits("at $scale")
            for (name in its) {
                val layout = layout(name)
                val text = layout.layoutInput.text
                assertEquals("$name at $scale", name.withNameParts(), text.text)
                val room = with(compose.density) { 184.dp.roundToPx() }
                assertTrue("$name at $scale is ${layout.size.width} wide", layout.size.width <= room)
                for (line in 0 until layout.lineCount - 1) {
                    val end = text[layout.getLineEnd(line) - 1]
                    assertTrue("$name at $scale, line $line ends with '$end'", end == ' ' || end == '\u200b')
                }
                val size = layout.layoutInput.style.fontSize.value
                // Only one long word is a reason for smaller letters.
                if (name.asNameParts().all { it.length <= 10 }) assertEquals("$name at $scale", 14f, size)
                assertTrue("$name at $scale has $size", size * scale >= 14f - 0.01f)
            }
        }
    }

    @Test
    fun `small letters are not made larger`() {
        val (small, usual) = 14.sp to 15.6.sp
        assertEquals("a name that fits", small, fittingSize(small, smallest = usual, room = 100) { 90 })
        assertEquals("a word that is too long", small, fittingSize(small, smallest = usual, room = 100) { 110 })
    }

    private fun layout(name: String): TextLayoutResult = mutableListOf<TextLayoutResult>().also {
        val node = compose.onAllNodes(hasText(name)).fetchSemanticsNodes().first()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(it)
    }.single()
}
