package io.github.handsomevictor.weather.ui.widgets

import androidx.compose.ui.test.assertIsSelected
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.ui.settings.SettingsTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

class WidgetPageTest : SettingsTestBase() {
    /** RefreshIntervalTest checks what WorkManager makes of it. */
    @Test
    fun `the refresh interval is chosen on the page, and is still there after a new start`() {
        open(R.string.settings_widgets).use {
            option("Every 30 minutes").assertIsSelected()
            choose("Every hour")
        }
        assertEquals(RefreshInterval.Hour, runBlocking { settings.widgetInterval.first() })
        open(R.string.settings_widgets).use { option("Every hour").assertIsSelected() }
    }

    @Test
    fun `every text is complete`() = checkTexts(R.string.settings_widgets)

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every text is complete on the smallest phone`() = checkTexts(R.string.settings_widgets)

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every text is complete on the smallest phone in Chinese`() = checkTexts(R.string.settings_widgets)
}
