package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.ui.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where a text begins a new line, on a narrow screen and with large letters. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-w411dp-h800dp")
class LineBreaksTest {
    @get:Rule
    val compose = createComposeRule()

    private var text by mutableStateOf("")
    private var room by mutableIntStateOf(400)
    private var fontScale by mutableFloatStateOf(1f)
    private var layout: TextLayoutResult? = null
    private val app get() = ApplicationProvider.getApplicationContext<WeatherApp>()

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
            Box(Modifier.width(room.dp).background(Color.White).testTag("text")) { content() }
        }
    }

    private fun showWholeWords() = show { WholeWords(text, color = Color.Black, style = STYLE, onTextLayout = { layout = it }) }

    /** Without the invisible characters. */
    private fun lines(text: String, room: Int, fontScale: Float = 1f): List<String> {
        this.text = text
        this.room = room
        this.fontScale = fontScale
        compose.waitForIdle()
        val layout = layout!!
        val shown = layout.layoutInput.text.text
        return (0 until layout.lineCount).map { shown.substring(layout.getLineStart(it), layout.getLineEnd(it)).replace("\u2060", "").replace('\u00a0', ' ').trim() }
    }

    /** What the independent tester has seen: "用，" was alone in its line. */
    @Test
    fun `a Chinese sentence without spaces begins a new line between two words`() {
        showWholeWords()
        val sentence = app.getString(R.string.globe_problem_source)
        assertEquals(listOf("地球的天气数据", "现在不可用，所以", "地球上没有颜色。"), lines(sentence, room = 160))
        // The longest part between two such places is "地球的天气".
        for (scale in listOf(1f, 1.3f, 2f)) for (room in (100 * scale).toInt()..400 step 6) {
            val lines = lines(sentence, room, scale)
            assertEquals(sentence, lines.joinToString(""))
            val short = lines.filter { line -> line.count { it.isLetter() } < 2 }
            assertEquals("$room dp, $scale: $lines", emptyList<String>(), short)
            for (word in listOf("地球", "天气", "数据", "现在", "不可用", "所以", "没有", "颜色")) {
                assertEquals("$room dp, $scale: $lines breaks $word", sentence.split(word).size, lines.sumOf { it.split(word).size - 1 } + 1)
            }
        }
    }

    @Test
    fun `a phrase that fits in a line is not broken`() {
        showWholeWords()
        assertEquals(listOf("体感 3° ·", "比昨天同一时间低 2°"), lines("体感 3° · 比昨天同一时间低 2°", room = 170))
        assertEquals(listOf("约 5 分钟后开始下雨，", "约 3 小时"), lines("约 5 分钟后开始下雨，约 3 小时", room = 170))
    }

    /** Whether there is any ink in this area. */
    private fun PixelMap.hasInk(area: Rect): Boolean = (area.top.toInt() until area.bottom.toInt().coerceAtMost(height)).any { y ->
        (area.left.toInt() until area.right.toInt().coerceAtMost(width)).any { x -> this[x, y].red < 0.8f }
    }

    private fun checkDots(name: String, separators: Int, layout: () -> TextLayoutResult) {
        var (atEnd, inside) = 0 to 0
        for (scale in listOf(1f, 1.3f, 2f)) for (next in 120..400 step 20) {
            room = next
            fontScale = scale
            compose.waitForIdle()
            val now = layout()
            val image = compose.onNodeWithTag("text").captureToImage().toPixelMap()
            val shown = now.layoutInput.text.text
            val dots = shown.indices.filter { shown[it] == '·' }
            assertEquals(separators, dots.size)
            for (dot in dots) {
                val line = now.getLineForOffset(dot)
                val isLast = shown.substring(dot + 1, now.getLineEnd(line)).isBlank()
                assertTrue("$name, $next dp, $scale: a line begins with the dot", shown.substring(now.getLineStart(line), dot).isNotBlank())
                assertEquals("$name, $next dp, $scale, dot at $dot", !isLast, image.hasInk(now.getBoundingBox(dot)))
                if (isLast) atEnd++ else inside++
            }
        }
        assertTrue("$name: $atEnd at the end of a line, $inside inside", atEnd > 3 && inside > 3)
    }

    @Test
    fun `a dot at the end of a line is not drawn`() {
        text = "Overcast · High 11°, low 9° · Feels like 8°"
        showWholeWords()
        checkDots("whole words", separators = 2) { layout!! }
    }

    @Test
    fun `a text with parts, as the source of the globe, has no dot at the end of a line either`() {
        text = "ECMWF forecast of 12:00 UTC · CC BY 4.0"
        show { TextWithDots(text, color = Color.Black, style = STYLE) }
        checkDots("parts", separators = 1) { compose.onNodeWithText(text).fetchSemanticsNode().textLayout() }
        // For a screen reader it is the same text as before.
        assertEquals(listOf(text), compose.onNodeWithText(text).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
    }

    @Test
    fun `a title with parts has no dot at the end of a line either`() {
        text = "Orange alert · Thunderstorms"
        show { FittingTitle(text.withWholeWords(), STYLE.copy(color = Color.Black), smallest = 12.sp) }
        checkDots("title", separators = 1) { compose.onNodeWithTag("text").fetchSemanticsNode().children.single().textLayout() }
    }

    @Test
    fun `a dot inside of a name stays`() {
        text = "弗拉基米尔·伊里奇"
        show { TextWithDots(text, color = Color.Black, style = STYLE) }
        room = 90
        compose.waitForIdle()
        val now = compose.onNodeWithText(text).fetchSemanticsNode().textLayout()
        assertTrue("${now.lineCount}", now.lineCount > 1)
        assertEquals(emptyList<Rect>(), now.dotsAtLineEnds())
    }

    private companion object {
        val STYLE = TextStyle(fontSize = 14.sp)
    }
}
