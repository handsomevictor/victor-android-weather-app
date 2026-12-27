package io.github.handsomevictor.weather.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onLast
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import org.junit.Assert.assertEquals

/** What a screen reader says for this node: its texts, and the descriptions of the pictures between them. */
internal fun SemanticsNode.spoken(): String {
    val texts = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    return (texts + config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).filter { it.isNotBlank() }.joinToString()
}

/** "Button", or what a tap does: a screen reader says one of them after the name. The handle of a sheet names its actions. */
private fun SemanticsNode.saysWhatItIs() = SemanticsProperties.Role in config ||
    config.getOrNull(SemanticsActions.OnClick)?.label != null || SemanticsActions.Dismiss in config

/**
 * Fails when somebody who only hears the page cannot use it: a button without a name, something to tap that does not say what it
 * is, two buttons that sound the same, or a picture with an empty description. The docs/device-checklist.md has the rest, which
 * only a person can judge.
 */
fun ComposeTestRule.assertPageCanBeHeard(where: String) {
    waitForIdle()
    // While a dialog is open, nobody gets to the page below it.
    val window = onAllNodes(isRoot()).onLast().fetchSemanticsNode().root
    val taps = onAllNodes(hasClickAction()).fetchSemanticsNodes()
        .filter { it.root === window && SemanticsProperties.IsDialog !in it.config }
    val problems = mutableListOf<String>()
    for (node in taps) {
        val isField = SemanticsActions.SetText in node.config
        if (!isField && node.spoken().isBlank()) problems += "no name: ${node.config}"
        if (!isField && !node.saysWhatItIs()) problems += "'${node.spoken()}' does not say that it is a button"
    }
    // The same choice can be there twice, below two titles. A link says its address, so the same name is the same page. Other
    // buttons with one name cannot be told apart.
    val opens = ApplicationProvider.getApplicationContext<Context>().getString(R.string.link_opens)
    val buttons = taps.filter {
        SemanticsProperties.Selected !in it.config && SemanticsProperties.ToggleableState !in it.config && opens !in it.spoken()
    }
    problems += buttons.groupBy { it.spoken() }.filter { (name, same) -> name.isNotBlank() && same.size > 1 }
        .map { (name, same) -> "'$name' is there ${same.size} times" }
    val described = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)).fetchSemanticsNodes()
    problems += described.filter { it.spoken().isBlank() }.map { "an empty description: ${it.config}" }
    assertEquals(where, emptyList<String>(), problems)
}
