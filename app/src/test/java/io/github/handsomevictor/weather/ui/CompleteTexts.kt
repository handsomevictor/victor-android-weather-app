package io.github.handsomevictor.weather.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.math.roundToInt

/** Fails when a text of the page is cut off or breaks inside of a word, or when a button is too small for a finger or has no name. */
fun ComposeTestRule.assertPageFits(where: String) {
    waitForIdle()
    val hasLayout = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
    val texts = onAllNodes(hasLayout, useUnmergedTree = true).fetchSemanticsNodes()
    assertTrue("$where: no texts", texts.isNotEmpty())
    for (node in texts) {
        val layout = node.textLayout()
        val text = layout.layoutInput.text.text
        val fits = !layout.multiParagraph.didExceedMaxLines && layout.multiParagraph.height <= layout.size.height + 1 &&
            // Not only the right end: for a centred text, it is measured in all of the room that the text could have.
            (0 until layout.lineCount).all { !layout.isLineEllipsized(it) && layout.lineWidth(it) <= layout.size.width + 1 }
        assertTrue("$where: '$text' is cut", fits)
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            val isInsideWord = text[end - 1].isInWord() && text[end].isInWord()
            assertTrue("$where: '$text' breaks before '${text.substring(end)}'", !isInsideWord)
        }
    }
    val smallest = with(density) { 48.dp.toPx() } - 1
    for (node in onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
        val hasName = listOf(SemanticsProperties.Text, SemanticsProperties.ContentDescription, SemanticsProperties.InputText).any { it in node.config }
        assertTrue("$where: ${node.config} has no name", hasName)
        // Only the buttons of Material have a shape. They are lower, but they keep the rest free around them.
        if (SemanticsProperties.Shape in node.config) continue
        assertTrue("$where: ${node.config} is only ${node.size}", node.size.width >= smallest && node.size.height >= smallest)
    }
    assertPageCanBeHeard(where)
}

/** The font scales of all texts on the screen, of the phone and of the app together. In every window that is open. */
fun ComposeTestRule.fontScales(): Set<Float> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        .map { it.textLayout().layoutInput.density.fontScale }.toSet()

/**
 * Fails when a text on the screen is hard to read, with the limits of docs/05-design.md. That is also so for a button that cannot
 * be used, and for a part of the page that is faded. The background is the colour that most pixels around the letters have. Use a
 * screen that is high enough for the whole page. While a dialog is open, only the dialog is looked at.
 */
fun ComposeTestRule.assertTextsAreReadable(where: String) {
    waitForIdle()
    // Only this node leads to the window of a dialog. The root of its texts gives the picture of the page below it.
    val dialogs = onAllNodes(isDialog())
    val window = if (dialogs.fetchSemanticsNodes().isEmpty()) onAllNodes(isRoot()).onLast() else dialogs.onLast()
    val image = window.captureToImage().toPixelMap()
    val (root, corner) = window.fetchSemanticsNode().run { root to boundsInRoot.topLeft }
    val texts = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        .filter { it.root === root }
    assertTrue("$where: no texts", texts.isNotEmpty())
    val tooWeak = texts.mapNotNull { node ->
        val (area, layout) = node.boundsInRoot.translate(-corner) to node.textLayout()
        // A skeleton measures its bars with letters that nobody sees.
        val isInvisible = layout.layoutInput.style.color == Color.Transparent
        if (area.isEmpty || layout.layoutInput.text.isBlank() || isInvisible) return@mapNotNull null
        val pixels = (area.top.toInt() until area.bottom.toInt()).flatMap { y -> (area.left.toInt() until area.right.toInt()).map { x -> image[x, y] } }
        // A sky has many colours that are almost the same. Of those, the one that is there most often.
        val background = pixels.groupBy { it.roughly() }.maxBy { it.value.size }.value.groupingBy { it }.eachCount().maxBy { it.value }.key
        val color = layout.layoutInput.style.color.compositeOver(background)
        val contrast = contrast(color, background)
        val needed = if (layout.layoutInput.style.fontSize.value > 24) 3.0 else 4.5
        // Even the thinnest letters have pixels with four fifths of their colour. Zero is a part of the page that is hidden.
        val drawn = pixels.maxOf { it.distanceTo(background) } / color.distanceTo(background)
        when {
            contrast < needed -> "'${layout.layoutInput.text}' has %.2f and needs $needed".format(contrast)
            drawn in 0.02f..0.75f -> "'${layout.layoutInput.text}' shows only %.0f %% of its colour".format(drawn * 100)
            else -> null
        }
    }
    assertEquals(where, emptyList<String>(), tooWeak)
}

private fun Color.roughly() = listOf(red, green, blue).map { (it * 10).roundToInt() }

/** Half of the way between two colours is half of the distance, other than with the luminance. */
private fun Color.distanceTo(other: Color): Float = abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue)

private fun contrast(one: Color, other: Color): Double {
    val (dark, light) = listOf(one.luminance() + 0.05, other.luminance() + 0.05).sorted()
    return light / dark
}

internal fun SemanticsNode.textLayout(): TextLayoutResult =
    mutableListOf<TextLayoutResult>().also { config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(it) }.singleOrNull()
        ?: error("No layout: $config")

private fun TextLayoutResult.lineWidth(line: Int): Float = getLineRight(line) - getLineLeft(line)

/** Also in a number or a time. Not in Chinese or Thai: they have no spaces, so a line can end between two of their words. */
private fun Char.isInWord() = isDigit() || this == ':' || isLetter() && Character.UnicodeScript.of(code) in WITH_SPACES

private val WITH_SPACES = setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC)
