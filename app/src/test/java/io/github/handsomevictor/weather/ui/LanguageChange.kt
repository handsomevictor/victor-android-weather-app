package io.github.handsomevictor.weather.ui

import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.AnnotatedString
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.Locale

/**
 * Shows a page. The result changes the language to Chinese while it is open. The app handles that itself: the page stays open, and also the
 * resources stay the same object. So a text that is kept together with them would not be made again.
 */
fun ComposeContentTestRule.showUntilLanguageChanges(page: @Composable () -> Unit): () -> Unit {
    lateinit var view: View
    setContent {
        view = LocalView.current
        AppTheme { page() }
    }
    waitForIdle()
    return {
        runOnUiThread {
            val chinese = Configuration(view.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
            @Suppress("DEPRECATION")
            view.resources.updateConfiguration(chinese, view.resources.displayMetrics)
            view.dispatchConfigurationChanged(chinese)
        }
        waitForIdle()
    }
}

/** Fails when a text, or a description for a screen reader, keeps the old language: the page has to say the same as one that is opened later. */
fun ComposeContentTestRule.assertFollowsLanguage(page: @Composable () -> Unit) {
    var opened by mutableIntStateOf(0)
    val change = showUntilLanguageChanges { key(opened) { page() } }
    val english = allTexts()
    change()
    val changed = allTexts()
    opened++
    val fresh = allTexts()
    assertTrue("the test changes the language: $fresh", fresh.any { it !in english })
    assertEquals(fresh, changed)
}

/** Everything that can be read or heard, also the names of the actions. */
private fun ComposeContentTestRule.allTexts(): List<String> {
    waitForIdle()
    val everything = SemanticsMatcher("everything") { true }
    return onAllNodes(everything, useUnmergedTree = true).fetchSemanticsNodes().flatMap(SemanticsNode::texts)
}

private fun SemanticsNode.texts(): List<String> = config.flatMap { (_, value) -> textsIn(value) }

private fun textsIn(value: Any?): List<String> = when (value) {
    is String -> listOf(value)
    is AnnotatedString -> listOf(value.text)
    is Iterable<*> -> value.flatMap(::textsIn)
    is AccessibilityAction<*> -> listOfNotNull(value.label)
    is CustomAccessibilityAction -> listOf(value.label)
    else -> emptyList()
}
