package io.github.handsomevictor.weather.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.filledButtonColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.weather.WeatherCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The check of the pages has to find what a user cannot read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompleteTextsTest {
    @get:Rule
    val compose = createComposeRule()

    private var dark by mutableStateOf(true)
    private var content by mutableStateOf<@Composable () -> Unit>({})

    private fun inBothThemes(content: @Composable () -> Unit, check: () -> Unit) {
        this.content = content
        for (theme in listOf(true, false)) {
            dark = theme
            check()
        }
    }

    private fun isReadable(content: @Composable () -> Unit) = inBothThemes(content) { compose.assertTextsAreReadable("dark: $dark") }

    private fun isWeak(what: String, content: @Composable () -> Unit) = inBothThemes(content) {
        val error = assertThrows(AssertionError::class.java) { compose.assertTextsAreReadable("dark: $dark") }
        assertEquals(error.message, true, what in error.message!!)
    }

    @Test
    fun `texts that are faded in any way are found`() {
        compose.setContent {
            AppTheme(dark) { Box(Modifier.fillMaxSize().background(AppTheme.colors.background)) { content() } }
        }
        isWeak("needs 4.5") { Button({}, enabled = false) { Text("Save") } }
        isWeak("of its colour") { Text("Save", Modifier.alpha(0.5f)) }
        isReadable { Button({}, enabled = false, colors = filledButtonColors()) { Text("Save") } }
        isReadable { Button({}) { Text("Save") } }
        isReadable { Text("Save", color = AppTheme.colors.textTertiary) }
        // A button that comes back later keeps its place.
        isReadable { Text("Save", Modifier.alpha(0f)) }
    }

    /** It has a window of its own. The page below it is not what the user reads. */
    @Test
    fun `the texts of a dialog are looked at`() {
        compose.setContent {
            AppTheme(dark) {
                Box(Modifier.fillMaxSize().background(AppTheme.colors.background)) { Text("Below", Modifier.alpha(0.5f)) }
                content()
            }
        }
        @Composable
        fun Question(color: Color) = AlertDialog({}, { TextButton({}) { Text("Delete") } }, title = { Text("Delete it?", color = color) })
        isWeak("'Delete it?' has") { Question(AppTheme.colors.divider) }
        isReadable { Question(AppTheme.colors.textPrimary) }
    }

    @Test
    fun `a screen reader can jump from card to card`() {
        compose.setContent { AppTheme(dark) { Column { SettingsCard("Units") {}; WeatherCard("Next 8 hours") {} } } }
        for (title in listOf("Units", "Next 8 hours")) compose.onNode(hasText(title) and isHeading()).assertExists()
    }

    @Test
    fun `what a screen reader cannot name is found`() {
        compose.setContent { AppTheme(dark) { Column { content() } } }
        fun hears(what: String?, content: @Composable () -> Unit) = inBothThemes(content) {
            if (what == null) return@inBothThemes compose.assertPageCanBeHeard("dark: $dark")
            val error = assertThrows(AssertionError::class.java) { compose.assertPageCanBeHeard("dark: $dark") }
            assertEquals(error.message, true, what in error.message!!)
        }
        hears("no name") { IconButton({}) { Icon(painterResource(R.drawable.ic_add), contentDescription = null) } }
        hears(null) { IconButton({}) { Icon(painterResource(R.drawable.ic_add), contentDescription = "Add") } }
        hears("does not say that it is a button") { Text("Tokyo", Modifier.clickable {}) }
        hears(null) { Text("Tokyo", Modifier.clickable(onClickLabel = "Weather") {}) }
        hears("'Cancel' is there 2 times") { repeat(2) { TextButton({}) { Text("Cancel") } } }
    }
}
