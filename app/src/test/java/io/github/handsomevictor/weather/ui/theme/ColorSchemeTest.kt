package io.github.handsomevictor.weather.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ColorSchemeTest {
    @get:Rule
    val compose = createComposeRule()

    /** A role that is forgotten would show the purple of Material. */
    @Test
    fun `every colour of Material components is one of our tokens`() {
        val forgotten = mutableListOf<String>()
        compose.setContent {
            for (dark in listOf(true, false)) {
                val colors = appColors(dark)
                val tokens = with(colors) {
                    listOf(background, surface, navBar, textPrimary, textSecondary, textTertiary, rain, temperature, temperatureText, divider) +
                        listOf(alertRed, alertOrange, alertYellow).flatMap { listOf(it.surface, it.text) }
                }.map { it.value.toLong() }
                val scheme = colors.toMaterial()
                ColorScheme::class.java.methods
                    .filter { it.returnType == Long::class.java && it.parameterCount == 0 && it.name.startsWith("get") }
                    .filterNot { it.name.startsWith("getScrim") || "Fixed" in it.name }
                    .filter { it.invoke(scheme) as Long !in tokens }
                    .mapTo(forgotten) { "${it.name}, dark: $dark" }
            }
        }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), forgotten.distinct())
    }
}
