package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The name of a place, on as many lines as it needs. A line only ends between two parts of the name. With very large letters
 * a single word can be wider than the room, as "Thiruvananthapuram" is: then the letters are smaller, but never smaller than
 * they are without the larger font.
 */
@Composable
fun PlaceText(name: String, style: TextStyle, modifier: Modifier = Modifier) {
    val shown = remember(name) { name.withNameParts() }
    val size = remember(name, style.fontSize) { NameSize(name.asNameParts(), style.fontSize) }
    // The invisible characters are only for the layout.
    Text(shown, modifier.semantics { text = AnnotatedString(name) }, style = style, autoSize = size)
}

/**
 * With invisible characters where a line may end: after a hyphen, a slash and a dot between two names, where Android would
 * rather break the word behind it. And with others where it may not end: a Chinese word stays in one piece. A long Chinese
 * name is no word but the sound of a foreign one, and may break everywhere except near its ends.
 */
internal fun String.withNameParts(): String = replace(AFTER_JOINT, BREAK_HERE)
    .replace(INSIDE_LONG_CHINESE, BREAK_HERE)
    .withWholeWords()

/** What stays on one line. */
internal fun String.asNameParts(): List<String> = withNameParts().split(' ', '\u200b').filter { it.isNotEmpty() }

/**
 * How large the letters can be, so that a text fits. Never larger than [largest], also when somebody has chosen letters that are smaller
 * than [smallest]. @param room in pixels, as the width of the text at a size.
 */
internal fun fittingSize(largest: TextUnit, smallest: TextUnit, room: Int, widthAt: (TextUnit) -> Int): TextUnit {
    var size = largest.value
    while (size > smallest.value) {
        val width = widthAt(size.sp)
        if (width <= room) return size.sp
        // Not quite exact, because the space between the letters does not shrink with them. So it is measured again.
        size *= room / width.toFloat() * 0.99f
    }
    return if (smallest.value < largest.value) smallest else largest
}

private data class NameSize(val parts: List<String>, val largest: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        if (performLayout(constraints, text, largest).breaksBetweenParts()) return largest
        val size = fittingSize(largest, smallest = largest.value.dp.toSp(), constraints.maxWidth) { size ->
            parts.maxOf { performLayout(Constraints(), AnnotatedString(it), size).size.width }
        }
        // The text is drawn with the last layout. Without this one, only a part of the name would be there.
        performLayout(constraints, text, size)
        return size
    }

    private fun TextLayoutResult.breaksBetweenParts() =
        (0 until lineCount - 1).all { layoutInput.text[getLineEnd(it) - 1].let { last -> last == ' ' || last == '\u200b' } }
}

private const val BREAK_HERE = "\u200b"
private val AFTER_JOINT = Regex("(?<=\\p{L}[-–/·])(?=\\p{L})")

/** At least three letters stay together at both ends. */
private val INSIDE_LONG_CHINESE = Regex("(?<=\\p{IsHan}{3})(?=\\p{IsHan}{4})|(?<=\\p{IsHan}{4})(?=\\p{IsHan}{3})")
