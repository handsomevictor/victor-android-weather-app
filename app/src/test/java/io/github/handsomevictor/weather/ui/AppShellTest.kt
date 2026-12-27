package io.github.handsomevictor.weather.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import io.github.handsomevictor.weather.ui.navigation.BottomBar
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.navigation.rememberNavigationState
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppShellTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showBar(news: Tab? = null) = compose.setContent {
        AppTheme {
            val navigation = rememberNavigationState()
            BottomBar(navigation.selectedTab, navigation::select, news = news)
        }
    }

    private fun tab(label: String) = compose.onNode(isSelectable() and hasText(label))

    @Test
    fun `the four tabs can be selected`() {
        showBar()
        tab("Weather").assertIsSelected()
        tab("Globe").performClick()
        tab("Globe").assertIsSelected()
        tab("Weather").assertIsNotSelected()
        listOf("Trip Climate", "Settings").forEach { tab(it).assertExists() }
        check(Tab.entries.size == 4)
    }

    @Test
    @Config(qualifiers = "zh")
    fun `the tabs are Chinese in Chinese`() {
        showBar()
        listOf("天气", "出行气候", "地球", "设置").forEach { compose.onNodeWithText(it).assertExists() }
    }

    /** The smallest phone with the largest font: every tab has only 80 dp. */
    private fun checkLabels(vararg labels: String) {
        RuntimeEnvironment.setFontScale(2f)
        showBar()
        for (label in labels) {
            tab(label).performClick()
            compose.assertPageFits("'$label' is open")
            val layouts = labels.map { text -> compose.onNode(hasText(text), useUnmergedTree = true).textLayout() }
            layouts.forEach { layout ->
                val words = layout.layoutInput.text.text.count { it == ' ' } + 1
                assertTrue("a word of '${layout.layoutInput.text}' is broken", layout.lineCount <= words)
            }
            assertEquals("the labels are not equally large", 1, layouts.distinctBy { it.layoutInput.style.fontSize }.size)
        }
    }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult =
        mutableListOf<TextLayoutResult>().also { fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(it) }.single()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `the largest font breaks no word of a tab`() = checkLabels("Weather", "Trip Climate", "Globe", "Settings")

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `the largest font breaks no Chinese word of a tab`() = checkLabels("天气", "出行气候", "地球", "设置")

    @Test
    fun `a new version is announced by the tab that leads to it`() {
        showBar(news = Tab.Settings)
        val news = hasContentDescription("New version available")
        compose.onNode(isSelectable() and news).assert(hasText("Settings"))
        compose.onAllNodes(news).assertCountEquals(1)
    }
}
