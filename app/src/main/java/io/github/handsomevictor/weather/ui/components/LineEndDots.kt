package io.github.handsomevictor.weather.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle

/**
 * The dot in "Overcast · High 10°" stands between two parts on one line. When the second part is on the next line, the dot separates
 * nothing any more and looks like a mistake. So a text does not draw a dot at the end of a line.
 *
 * Give [onTextLayout] to the text, and put [modifier] behind all of its other modifiers. A text without any dot costs nothing.
 */
@Stable
class LineEndDots internal constructor() {
    private var dots by mutableStateOf<Path?>(null)

    val onTextLayout: (TextLayoutResult) -> Unit = { layout ->
        dots = layout.dotsAtLineEnds().takeIf { it.isNotEmpty() }?.let { areas -> Path().apply { areas.forEach(::addRect) } }
    }

    val modifier: Modifier = Modifier.drawWithContent {
        val dots = dots
        if (dots == null) drawContent() else clipPath(dots, ClipOp.Difference) { this@drawWithContent.drawContent() }
    }
}

@Composable
fun rememberLineEndDots(): LineEndDots = remember { LineEndDots() }

/** Where the dots are that must not be seen. The end of the whole text is no place for one either. */
internal fun TextLayoutResult.dotsAtLineEnds(): List<Rect> {
    val text = layoutInput.text.text
    return (0 until lineCount).mapNotNull { line ->
        val last = getLineEnd(line, visibleEnd = true) - 1
        // A dot inside of a name has no space before it, and belongs to the name.
        if (last < getLineStart(line) || text[last] != DOT || last > 0 && !text[last - 1].isSpace()) null else getBoundingBox(last)
    }
}

/**
 * A text of several parts with dots between them. A new line never starts with a dot, and a dot at the end of a line is not drawn. A number
 * stays with the word before it.
 */
@Composable
fun TextWithDots(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current) {
    val shown = remember(text) { text.replace(SPACE_TO_KEEP, "$NO_BREAK_SPACE") }
    val dots = rememberLineEndDots()
    // The other kind of space is only for the layout.
    val spoken = if (shown == text) modifier else modifier.semantics { this.text = AnnotatedString(text) }
    Text(shown, spoken.then(dots.modifier), color = color, style = style, onTextLayout = dots.onTextLayout)
}

private fun Char.isSpace() = isWhitespace() || this == NO_BREAK_SPACE

private const val DOT = '·'
private val SPACE_TO_KEEP = Regex(" (?=$DOT)|(?<=\\p{L}) (?=\\d)")
internal const val NO_BREAK_SPACE = '\u00a0'
