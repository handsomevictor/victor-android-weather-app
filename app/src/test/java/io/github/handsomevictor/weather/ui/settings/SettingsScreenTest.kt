package io.github.handsomevictor.weather.ui.settings

import android.app.UiModeManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** From the tap on an option to what it changes. */
class SettingsScreenTest : SettingsTestBase() {
    private fun View.texts(): List<String> = when (this) {
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        is TextView -> listOf(text.toString())
        else -> emptyList()
    }

    @Test
    @Config(qualifiers = "w411dp-h2500dp")
    fun `what is needed often is at the top, and the pages for developers are at the end`() {
        val cards = listOf("Home screen widgets", "Official alerts", "Temperature", "Theme", "Language", "Your key", "About", "Debug: data")
        open().use {
            val tops = cards.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot.top }
            assertEquals(tops.sorted(), tops)
        }
    }

    @Test
    fun `a chosen unit is used at once, and still after a new start`() {
        val chosen = listOf("Fahrenheit (°F)", "Metres per second (m/s)", "Inches (in)")
        open().use { app ->
            option("Celsius (°C)").assertIsSelected()
            chosen.forEach(::choose)
            for (text in listOf("Celsius (°C)", "Kilometres per hour (km/h)", "Millimetres (mm)")) option(text).assertIsNotSelected()
            val units = runBlocking { settings.units.first() }
            assertEquals(Units(TemperatureUnit.Fahrenheit, WindUnit.MetersPerSecond, PrecipitationUnit.Inches), units)

            // 13 widgets in both themes with their sample weather of 9 degrees.
            compose.onNodeWithText("Debug: widgets").performScrollTo().performClick()
            compose.waitForIdle()
            app.onActivity { activity -> assertEquals(2 * 13, activity.window.decorView.texts().count { it == "48°" }) }
        }
        open().use { for (text in chosen) option(text).assertIsSelected() }
    }

    @Test
    fun `the theme is given to Android, and is still chosen after a new start`() {
        val android = shadowOf(context.getSystemService(UiModeManager::class.java))
        open().use {
            for ((text, mode) in listOf("Light" to UiModeManager.MODE_NIGHT_NO, "Dark" to UiModeManager.MODE_NIGHT_YES)) {
                choose(text)
                compose.waitUntil(5_000) { android.applicationNightMode == mode }
            }
        }
        open().use { option("Dark").assertIsSelected() }
        // The language has the same option.
        open().use { compose.onAllNodes(hasText("Follow the system"))[0].performScrollTo().performClick() }
        compose.waitUntil(5_000) { android.applicationNightMode == UiModeManager.MODE_NIGHT_AUTO }
    }

    @Test
    @Config(qualifiers = "w411dp-h2500dp")
    fun `every text is readable`() = checkColors()

    @Test
    @Config(qualifiers = "w411dp-h2500dp-night")
    fun `every text is readable in the dark`() = checkColors()

    @Test
    fun `every text is complete`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every text is complete on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every text is complete on the smallest phone in Chinese`() = checkTexts()
}
