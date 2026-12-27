package io.github.handsomevictor.weather

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.core.AppLanguage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppStartTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @After
    fun resetLanguage() = AppLanguage.System.apply(compose.activity)

    private fun tab(label: String) = compose.onNode(isSelectable() and hasText(label))

    @Test
    fun changingTheLanguageKeepsTheOpenTab() {
        AppLanguage.English.apply(compose.activity)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Trip Climate")).fetchSemanticsNodes().isNotEmpty() }
        tab("Settings").performClick()

        AppLanguage.Chinese.apply(compose.activity)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("出行气候")).fetchSemanticsNodes().isNotEmpty() }
        tab("设置").assertIsSelected()
    }
}
