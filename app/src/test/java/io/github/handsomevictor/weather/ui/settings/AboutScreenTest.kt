package io.github.handsomevictor.weather.ui.settings

import android.content.Intent
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

class AboutScreenTest : SettingsTestBase() {
    @Test
    fun `it shows the version, the words that the licences ask for, and links`() {
        open(R.string.about_title).use {
            compose.onNodeWithText(BuildConfig.VERSION_NAME).assertExists()
            row("Weather data by Open-Meteo.com").performClick()
            val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertEquals("https://open-meteo.com/", opened.dataString)
            compose.onNodeWithText("based on data and products of the European Centre", substring = true).performScrollTo()
            for (source in listOf("Météo-France", "KDE public alert server", "Natural Earth", "GeoNames")) row(source)
        }
    }

    @Test
    fun `without a browser it says so`() {
        open(R.string.about_title).use {
            shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true)
            row("Source code").performClick()
            compose.waitForIdle()
            assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
            assertEquals("There is no browser on this phone.", ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun `the text of the licence can be read in the app`() {
        open(R.string.about_title, R.string.libraries_title).use {
            row("Protocol Buffers")
            compose.onNodeWithText("Mozilla Public License 2.0").performScrollTo()
        }
        open(R.string.about_title, R.string.about_licence).use {
            compose.waitUntil { compose.onAllNodesWithText("TERMS AND CONDITIONS", substring = true).fetchSemanticsNodes().isNotEmpty() }
            // One paragraph, although it has several lines in the file.
            compose.onNodeWithText("the copyright owner or entity authorized by the copyright owner", substring = true).assertExists()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h4000dp")
    fun `every text is readable`() = checkColors(R.string.about_title)

    @Test
    @Config(qualifiers = "w411dp-h4000dp-night")
    fun `every text is readable in the dark`() = checkColors(R.string.about_title)

    private fun checkPages() {
        checkTexts(R.string.about_title)
        checkTexts(R.string.about_title, R.string.libraries_title)
    }

    @Test
    fun `every text is complete`() = checkPages()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every text is complete on the smallest phone`() = checkPages()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every text is complete on the smallest phone in Chinese`() = checkPages()
}
