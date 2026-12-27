package io.github.handsomevictor.weather.ui.theme

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WindowColorsTest {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    /** Android sets them only once, at the start. */
    @Test
    fun `the window and the bars of the system change with the theme`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        var dark by mutableStateOf(false)
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.onActivity { activity -> activity.setContent { AppTheme(dark) {} } }
            for (isDark in listOf(false, true, false)) {
                dark = isDark
                compose.waitForIdle()
                app.onActivity { activity ->
                    val window = activity.window
                    val wanted = context.getColor(if (isDark) R.color.dark_background else R.color.light_background)
                    assertEquals(wanted, (window.decorView.background as ColorDrawable).color)
                    assertEquals(!isDark, WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars)
                }
            }
        }
    }

    /** In landscape the three buttons of Android lie on the page, and not on the bar with the tabs. */
    @Test
    fun `the buttons of the phone have the colour that fits to what is behind them`() {
        var isPageDark by mutableStateOf(false)
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.onActivity { activity -> activity.setContent { AppTheme(dark = false) { if (isPageDark) LightSignsAtTheTop() } } }
            fun areDark(buttons: Insets, onDarkPage: Boolean): Boolean {
                isPageDark = onDarkPage
                compose.waitForIdle()
                app.onActivity { activity ->
                    val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), buttons).build()
                    ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
                }
                compose.waitForIdle()
                var result = false
                app.onActivity { activity -> result = WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightNavigationBars }
                return result
            }
            val below = Insets.of(0, 0, 0, 48)
            assertTrue("on the tabs", areDark(below, onDarkPage = false) && areDark(below, onDarkPage = true))
            for (beside in listOf(Insets.of(48, 0, 0, 0), Insets.of(0, 0, 48, 0))) {
                assertTrue("on a light page", areDark(beside, onDarkPage = false))
                assertFalse("on the sky", areDark(beside, onDarkPage = true))
            }
        }
    }
}
