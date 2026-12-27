package io.github.handsomevictor.weather.ui.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.ui.WholeApp
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole app with its real settings. It loads nothing, because it may not use the position and has no saved place. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
abstract class SettingsTestBase {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val settings = Settings(context.settings)

    /** The store lives as long as the test process, so it remembers the test before. */
    @Before
    fun forgetEverything() = runBlocking<Unit> { context.settings.edit { it.clear() } }

    /** Starts the app, opens the settings, and then one of the [pages] after the other. They are the titles of the rows. */
    protected fun open(@StringRes vararg pages: Int): ActivityScenario<MainActivity> {
        val app = ActivityScenario.launch(MainActivity::class.java)
        // Without a finger. Android draws the light below one with its own clock, and the test of the colours would see it.
        fun SemanticsNodeInteraction.open() = performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(isSelectable() and hasText(context.getString(R.string.tab_settings))).open()
        pages.forEach { row(context.getString(it)).open() }
        compose.waitForIdle()
        return app
    }

    protected fun option(text: String): SemanticsNodeInteraction = compose.onNode(isSelectable() and hasText(text)).performScrollTo()

    /** Waits for the page, because it shows what was saved, and saving happens in the background. */
    protected fun choose(text: String) {
        option(text).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(isSelected() and hasText(text)).fetchSemanticsNodes().size == 1 }
    }

    protected fun row(text: String): SemanticsNodeInteraction = compose.onNode(hasClickAction() and hasText(text)).performScrollTo()

    /** With the largest fonts too. The tests give the size of the screen, the language and the theme. */
    protected fun checkTexts(@StringRes vararg pages: Int) {
        val page = pages.lastOrNull()?.let(context::getString) ?: "settings"
        for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            open(*pages).use { compose.assertPageFits("$page at $scale") }
        }
    }

    /** The screen of the test has to be higher than the page. */
    protected fun checkColors(@StringRes vararg pages: Int) =
        open(*pages).use { compose.assertTextsAreReadable(pages.lastOrNull()?.let(context::getString) ?: "settings") }
}
