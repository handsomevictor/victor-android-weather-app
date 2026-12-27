package io.github.handsomevictor.weather.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinksTest {
    @get:Rule
    val compose = createComposeRule()

    private fun check() {
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme { OpenMeteoLink() }
            }
        }
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            compose.assertPageFits("at $scale")
        }
        compose.onNode(hasClickAction()).performClick()
        assertEquals("https://open-meteo.com/", shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.dataString)
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `the source of the weather is a link next to it`() = check()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `the source of the weather is a link next to it in Chinese`() = check()
}
