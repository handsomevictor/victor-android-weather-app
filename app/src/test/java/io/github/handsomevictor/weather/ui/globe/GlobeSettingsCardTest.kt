package io.github.handsomevictor.weather.ui.globe

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.ui.settings.SettingsTestBase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The whole app: from the switch on the settings page to what the globe reads. */
class GlobeSettingsCardTest : SettingsTestBase() {
    private val isBorderSwitch get() = isToggleable() and hasText(context.getString(R.string.globe_borders))

    private fun borderSwitch(): SemanticsNodeInteraction = compose.onNode(isBorderSwitch).performScrollTo()

    private fun showsBorders() = runBlocking { GlobeSettings(context.settings).showsBorders.first() }

    @Test
    fun `borders are off until the user wants them, and stay on after a new start`() {
        open().use {
            borderSwitch().assertIsOff()
            assertEquals(false, showsBorders())
            borderSwitch().performClick()
            compose.waitUntil(5_000) { compose.onAllNodes(isBorderSwitch and isOn()).fetchSemanticsNodes().size == 1 }
            assertEquals(true, showsBorders())
        }
        open().use {
            compose.waitUntil(5_000) { compose.onAllNodes(isBorderSwitch and isOn()).fetchSemanticsNodes().size == 1 }
            borderSwitch().assertIsOn()
        }
    }
}
