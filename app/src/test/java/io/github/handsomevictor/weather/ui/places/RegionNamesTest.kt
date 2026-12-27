package io.github.handsomevictor.weather.ui.places

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.components.FittingName
import io.github.handsomevictor.weather.ui.textLayout
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** The region and the country of a place, with the largest letters, in the room that they have beside the temperature on the smallest phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RegionNamesTest {
    @get:Rule
    val compose = createComposeRule()

    private var name by mutableStateOf("")
    private var room by mutableIntStateOf(0)

    /** Every region in the list of cities. */
    private fun regions(column: Int, language: Locale): List<Pair<String, String>> = File("src/main/assets/cities.tsv").readLines().map { it.split('\t') }
        .filter { it[column].isNotEmpty() }.map { it[column] to Locale.Builder().setRegion(it[4]).build().getDisplayCountry(language) }.distinct()

    private fun check(names: List<String>) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, SCALE)) {
                AppTheme(dark = true) { Box(Modifier.width(room.dp)) { FittingName(name, MaterialTheme.typography.bodySmall) } }
            }
        }
        val broken = mutableListOf<String>()
        var smallest = Float.MAX_VALUE
        for (width in listOf(ROOM_IN_LIST, 160, 240)) for (next in names) {
            room = width
            name = next
            compose.waitForIdle()
            val node = compose.onNodeWithText(next).fetchSemanticsNode()
            // A screen reader gets the name without the invisible characters.
            assertEquals(listOf(next), node.config[SemanticsProperties.Text].map { it.text })
            val layout = node.textLayout()
            val text = layout.layoutInput.text.text
            val lines = (0 until layout.lineCount).map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)).filterNot { letter -> letter in INVISIBLE } }
            if (lines.dropLast(1).any { it.last() !in ENDS } || layout.didOverflowWidth || layout.didOverflowHeight) broken += "$lines in $width dp"
            if (width == ROOM_IN_LIST) smallest = minOf(smallest, layout.layoutInput.style.fontSize.value)
        }
        assertEquals(emptyList<String>(), broken)
        assertTrue("$smallest sp are too small", smallest * SCALE >= 10)
    }

    @Test
    fun `no English name is broken inside of a word`() = check(
        listOf(
            "Massachusetts, United States", "Emilia-Romagna, Italy", "Saxony-Anhalt, Germany", "Île-de-France Region, France", "Auvergne-Rhône-Alpes, France",
            "Provence-Alpes-Côte d’Azur, France", "Autonomous Region in Muslim Mindanao, South Georgia and the South Sandwich Islands",
        ) + regions(5, Locale.ENGLISH).map { (region, country) -> "$region, $country" },
    )

    @Test
    @Config(qualifiers = "zh")
    fun `no Chinese name is broken inside of a word`() = check(
        listOf("德国 · 萨克森-安哈尔特", "意大利 · Emilia-Romagna", "圣文森特和格林纳丁斯 · 圣克里斯托瓦尔省") +
            regions(6, Locale.CHINESE).map { (region, country) -> "$country · $region" },
    )

    private companion object {
        /** Of the smallest phone: without the edges, the symbol, the temperature and the handle. */
        const val ROOM_IN_LIST = 112
        const val SCALE = 2f
        const val INVISIBLE = "\u200b\u2060"
        const val ENDS = " -"
    }
}
