package io.github.handsomevictor.weather.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.ui.fontScales
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.WithFontSize
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AppDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `every text of a dialog has the size of the page`() {
        RuntimeEnvironment.setFontScale(1.15f)
        compose.setContent {
            WithFontSize(FontSize.Large) {
                AppTheme {
                    AppDialog(
                        onDismissRequest = {},
                        title = { Text("Title") },
                        text = { Text("Text") },
                        confirmButton = { TextButton({}) { Text("Yes") } },
                        dismissButton = { TextButton({}) { Text("No") } },
                    )
                }
            }
        }
        compose.onNode(isDialog()).assertExists()
        assertEquals(setOf(1.15f * 1.15f), compose.fontScales())
    }

    /** Every window begins with the font size of the phone alone. Whoever adds a menu or a tooltip has to think of that, as [AppDialog] does. */
    @Test
    fun `no other file opens a window with texts`() {
        val window = Regex("""import androidx\.compose\.[\w.]+\.(\*|\w*(Dialog|Popup|Menu|MenuBox|Tooltip|TooltipBox|ModalBottomSheet)\w*)$""")
        val files = File("src/main/java").walk().filter { file -> file.isFile && file.readLines().any(window::matches) }.map { it.name }
        assertEquals(listOf("AppDialog.kt"), files.toList())
    }
}
