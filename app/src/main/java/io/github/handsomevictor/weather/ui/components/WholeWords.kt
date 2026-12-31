package io.github.handsomevictor.weather.ui.components

import android.icu.text.BreakIterator
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * A text that may need two lines. A new line only starts at a space, also in Chinese. When there is no room for that, because a
 * Chinese sentence has no spaces, it starts between two words.
 *
 * @param isParagraph several sentences. Their lines are full, so in Chinese every one can end between two words.
 * @param onTextLayout gets the lines, for tests.
 */
@Composable
fun WholeWords(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, style: TextStyle = LocalTextStyle.current,
    isParagraph: Boolean = false, onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val words = remember(text) { text.withWholeWords(::chineseWords) }
    val phrases = remember(text, isParagraph) { if (isParagraph) words else text.withWholeWords() }
    val shown = remember { ShownLines() }
    // The invisible characters are only for the layout. The lines are there for everything that asks where a letter is, also for the tests.
    val spoken = modifier.clearAndSetSemantics {
        this.text = AnnotatedString(text)
        getTextLayoutResult { results -> shown.lines?.let(results::add) == true }
    }
    if (words == phrases) {
        return Lines(phrases, spoken, color, style) {
            shown.inPhrases = it
            onTextLayout(it)
        }
    }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val widest = remember(phrases, measurer, style) {
        phrases.parts(BreakIterator.getLineInstance(Locale.CHINESE)).maxOf { measurer.measure(it.trim(), style, softWrap = false).size.width }
    }
    Layout(
        content = {
            // Only one of them gets a place, and the text is said by both together.
            Lines(phrases, Modifier.clearAndSetSemantics {}, color, style) {
                shown.inPhrases = it
                onTextLayout(it)
            }
            Lines(words, Modifier.clearAndSetSemantics {}, color, style.copy(lineBreak = EVEN_LINES)) {
                shown.inWords = it
                onTextLayout(it)
            }
        },
        spoken,
    ) { (inPhrases, inWords), constraints ->
        shown.isInWords = widest > constraints.maxWidth
        val lines = (if (shown.isInWords) inWords else inPhrases).measure(constraints)
        layout(lines.width, lines.height) { lines.place(0, 0) }
    }
}

/** Which of the two layouts is on the screen. Nothing is drawn again because of it. */
private class ShownLines {
    var inPhrases: TextLayoutResult? = null
    var inWords: TextLayoutResult? = null
    var isInWords = false
    val lines get() = if (isInWords) inWords else inPhrases
}

@Composable
private fun Lines(text: String, modifier: Modifier, color: Color, style: TextStyle, onTextLayout: (TextLayoutResult) -> Unit) {
    val dots = rememberLineEndDots()
    Text(
        text, modifier.then(dots.modifier), color = color, style = style,
        onTextLayout = {
            dots.onTextLayout(it)
            onTextLayout(it)
        },
    )
}

/**
 * Between two Chinese characters a line can end everywhere. An invisible character forbids that. The
 * space between a word and its number becomes one that does not break: "low 6°", "最低 6°" and "3 小时" stay
 * together, and so does "12月30日". Its time may stand in the next line, because all of it can be too wide. A dot between two parts stays
 * at the end of the line, a new one never starts with it.
 *
 * @param places where a line may end in a Chinese phrase all the same.
 */
internal fun String.withWholeWords(places: (String) -> Set<Int> = { emptySet() }): String {
    val text = this
    val free = places(text)
    return buildString {
        for ((index, here) in text.withIndex()) {
            val before = text.getOrNull(index - 1)
            val after = text.getOrNull(index + 1)
            val isDate = before?.isDigit() == true && here in DATE || before == '月' && here.isDigit()
            if (here.isHan() && before?.isHan() == true && index !in free || isDate) append(WORD_JOINER)
            val staysTogether = before != null && after != null &&
                (before.isLetter() && before != '日' && (after.isDigit() || after == '-') || before.isDigit() && after.isHan() || after == '·')
            append(if (here == ' ' && staysTogether) NO_BREAK_SPACE else here)
        }
    }
}

/**
 * Between which letters of a Chinese text a line may end when it is too long: between two words that Android knows. A word of one letter
 * stays with those beside it, so "不可用" and "地球的" are never broken, and no letter stands alone in its line.
 */
internal fun chineseWords(text: String): Set<Int> {
    // Shorter phrases fit everywhere, also with the largest letters.
    if (!LONG_PHRASE.containsMatchIn(text)) return emptySet()
    var end = 0
    return text.parts(BreakIterator.getWordInstance(Locale.CHINESE)).zipWithNext().mapNotNullTo(mutableSetOf()) { (word, next) ->
        end += word.length
        end.takeIf { word.length > 1 && next.length > 1 && (word + next).all { it.isHan() } }
    }
}

private fun String.parts(iterator: BreakIterator): List<String> {
    iterator.setText(this)
    return generateSequence(iterator.first()) { iterator.next() }.takeWhile { it != BreakIterator.DONE }.zipWithNext(::substring).toList()
}

/**
 * For names and addresses that are wider than a small phone with a large font. Android does not break them after a hyphen, a dot
 * or a slash, but inside of a word, so a long one gets places for that. A short one stays as it is.
 */
internal fun String.withBreaksInLongNames(): String = replace(LONG_NAME) { name -> name.value.replace(JOINT, "$0$BREAK_HERE") }

/**
 * A name of any length, such as the region and the country of a place, in as many lines as it needs. A new line only starts at a space or after
 * a hyphen. When a word is wider than the room, all letters get smaller.
 */
@Composable
fun FittingName(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    FittingText(text, remember(text) { text.withWholeWords() }, style, with(LocalDensity.current) { SMALL.toSp() }, modifier, maxLines = Int.MAX_VALUE, isName = true)

/**
 * Makes a title as large as possible, from the size of [style] down to [smallest], with at most [maxLines] lines and no broken word. A
 * name that is still too long gets more lines, and a word that is too long gets even smaller letters: a title is never cut. Android
 * does not break a name after its hyphens, so the text gets places for that.
 */
@Composable
fun FittingTitle(text: String, style: TextStyle, smallest: TextUnit, modifier: Modifier = Modifier, maxLines: Int = 2) =
    FittingText(text, text, style, smallest, modifier, maxLines, isName = false)

/**
 * @param prepared the same text, with invisible characters that say where a line may not end.
 * @param isName a line only ends at a space or after a hyphen, also in Chinese, and a comma never stands alone.
 */
@Composable
private fun FittingText(text: String, prepared: String, style: TextStyle, smallest: TextUnit, modifier: Modifier, maxLines: Int, isName: Boolean) {
    val shown = remember(prepared) { prepared.replace(HYPHEN_IN_WORD, "-$BREAK_HERE") }
    val dots = rememberLineEndDots()
    BasicText(
        shown, modifier.semantics { this.text = AnnotatedString(text) }.then(dots.modifier), style = style,
        onTextLayout = dots.onTextLayout, autoSize = FittingSize(smallest, style.fontSize, maxLines, isName),
    )
}

private data class FittingSize(val smallest: TextUnit, val largest: TextUnit, val maxLines: Int, val isName: Boolean) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        var size = largest.value
        // Of those with more lines than wished for, the one with the fewest.
        var best: Pair<Float, Int>? = null
        while (size >= minOf(TINY, smallest.value) && (size >= smallest.value || best == null)) {
            val layout = performLayout(constraints, text, size.sp)
            if (layout.fits()) {
                if (layout.lineCount <= maxLines) return size.sp
                if (best == null || layout.lineCount < best.second) best = size to layout.lineCount
            }
            size--
        }
        return best?.first?.sp ?: smallest
    }

    private fun TextLayoutResult.fits(): Boolean {
        val letters = layoutInput.text.text
        return !didOverflowHeight && (0 until lineCount - 1).all { line ->
            val end = getLineEnd(line)
            if (isName) letters[end - 1] == ' ' || letters[end - 1] == BREAK_HERE else !letters[end - 1].isInWord() || !letters[end].isInWord()
        }
    }

    private fun Char.isInWord() = isLetter() && !isHan()
}

private fun Char.isHan() = Character.UnicodeScript.of(code) == Character.UnicodeScript.HAN

private val HYPHEN_IN_WORD = Regex("(?<=\\p{L})-(?=\\p{L})")
/** Without them, the last line of a sentence often has a single word. */
private val EVEN_LINES = LineBreak(LineBreak.Strategy.Balanced, LineBreak.Strictness.Normal, LineBreak.WordBreak.Default)
private val LONG_PHRASE = Regex("\\p{IsHan}{6,}")
private val LONG_NAME = Regex("\\S{16,}")
private val JOINT = Regex("(?<=\\p{L})[-.](?=\\p{L})|/(?=\\p{L})")

/** As large as the small texts of a phone with the usual font size. */
private val SMALL = 10.dp

/** Nobody can read less. */
private const val TINY = 6f
private const val BREAK_HERE = '\u200b'
private const val WORD_JOINER = '\u2060'
private const val DATE = "月日"
