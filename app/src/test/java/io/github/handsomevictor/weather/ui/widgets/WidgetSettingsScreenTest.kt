package io.github.handsomevictor.weather.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.work.RefreshOutcome
import io.github.handsomevictor.weather.work.RefreshTrigger
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    /** Every trigger with every result, in a list that is much longer than the real one. */
    private val refreshes = RefreshTrigger.entries.flatMap { trigger -> RefreshOutcome.entries.map { trigger to it } }
        .mapIndexed { i, (trigger, outcome) -> LoggedRefresh(i.toLong(), Instant.parse("2026-12-23T13:13:27Z").minusSeconds(i * 3_600L), trigger, outcome) }

    private var dark by mutableStateOf(true)
    private var fontScale by mutableStateOf(1f)

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AppTheme(dark) {
                Box(Modifier.background(AppTheme.colors.background)) { SettingsPage("Widgets", onBack = {}) { RefreshLogCard(refreshes) } }
            }
        }
    }

    private fun checkTexts() {
        show()
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            compose.assertPageFits("the log at $scale")
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every word of the log is whole on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `every word of the log is whole on the smallest phone in Chinese`() = checkTexts()

    @Test
    @Config(qualifiers = "w411dp-h3000dp")
    fun `the log is readable in both themes`() {
        show()
        for (theme in listOf(true, false)) {
            dark = theme
            compose.assertTextsAreReadable("dark: $theme")
        }
    }
}
