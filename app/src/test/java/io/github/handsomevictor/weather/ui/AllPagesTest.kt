package io.github.handsomevictor.weather.ui

import android.app.NotificationManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.ui.navigation.Tab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.min

/**
 * One way through the real app that opens every page, every dialog and the message about a deleted place. The tests of the pages look
 * at more states of each page. This one finds a page that nobody has thought of there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AllPagesTest {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun forgetEverything() = runBlocking<Unit> { context.settings.edit { it.clear() } }

    /** So that the app asks for them. */
    @Before
    fun forbidNotifications() = shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)

    /** Without a finger, because Android draws the light below one with its own clock. */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
    private fun isThere(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(matcher: SemanticsMatcher) = try {
        compose.waitUntil(20_000) { isThere(matcher) }
    } catch (tooLate: ComposeTimeoutException) {
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().map { it.spoken() }
        throw AssertionError("This does not come: ${matcher.description}. On the screen: $texts", tooLate)
    }

    private fun text(@StringRes text: Int) = context.getString(text)
    private fun named(@StringRes text: Int) = hasText(text(text)) or hasContentDescription(text(text))

    private fun tab(@StringRes name: Int) {
        // The second time goes to the first page of the tab.
        repeat(2) { compose.onNode(isSelectable() and hasText(text(name))).tap() }
        compose.waitForIdle()
    }

    private fun tap(@StringRes button: Int) {
        val matcher = hasClickAction() and named(button)
        waitFor(matcher)
        compose.onAllNodes(matcher).onFirst().tap()
    }

    /** @param title null when the page has no name of its own in the resources. */
    private fun open(@StringRes button: Int, @StringRes title: Int? = null) {
        tap(button)
        if (title != null) waitFor(isHeading() and hasText(text(title)))
        compose.waitForIdle()
    }

    /** The first result of the search, from the list of cities in the app. */
    private fun find(name: String): SemanticsNodeInteraction {
        compose.onNode(hasSetTextAction()).performTextInput(name)
        val result = hasClickAction() and hasText(name) and hasSetTextAction().not()
        waitFor(result)
        return compose.onAllNodes(result).onFirst()
    }

    /**
     * Something may arrive from the database while the page is looked at, and appear slowly. So a page that is not right is looked at
     * again. What is really wrong is still wrong a moment later.
     */
    private fun walk(look: (String) -> Unit) = walkOnce { page ->
        repeat(2) {
            try {
                return@walkOnce look(page)
            } catch (_: AssertionError) {
                Thread.sleep(200)
                compose.waitForIdle()
            }
        }
        look(page)
    }

    private fun walkOnce(check: (String) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { app ->
        fun back() {
            app.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        waitFor(hasText(text(R.string.location_question)))
        check("weather, the question about the location")
        tab(R.string.tab_climate)
        check("climate without a place")
        open(R.string.climate_choose_place, R.string.climate_choose_place)
        check("places for the climate without any")
        tab(R.string.tab_weather)
        open(R.string.places_add, R.string.places_title)
        check("places without any")
        val city = if (text(R.string.widget_language) == "zh") "东京" else "Tokyo"
        val found = find(city)
        check("results of the search")
        found.tap()
        waitFor(isHeading() and hasText(city))
        check("weather of a place")
        open(R.string.places_add, R.string.places_title)
        waitFor(hasClickAction() and hasText(city))
        check("places")
        compose.onNode(hasClickAction() and hasText(city)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == text(R.string.places_delete) }.action()
        waitFor(named(R.string.places_undo))
        check("a place is deleted")
        tap(R.string.places_undo)
        back()

        // The page of the climate begins with the first place, which has no data without a connection.
        tab(R.string.tab_climate)
        waitFor(named(R.string.climate_add_place_description))
        check("climate of a place")
        open(R.string.climate_add_place_description, R.string.climate_choose_place)
        waitFor(hasText(city))
        check("places for the climate")

        tab(R.string.tab_globe)
        check("globe")

        tab(R.string.tab_settings)
        check("settings")
        open(R.string.settings_widgets, R.string.widgets_title)
        // The start of the app is not in the list, because it says nothing about the work in the background.
        waitFor(hasText(text(R.string.widgets_log_empty)))
        check("widgets")
        back()
        open(R.string.alerts_official, R.string.alerts_title)
        waitFor(named(R.string.alerts_switch))
        check("alerts are off")
        tap(R.string.alerts_switch)
        waitFor(named(R.string.alerts_permission_later))
        check("the question about notifications")
        tap(R.string.alerts_permission_later)
        compose.waitForIdle()
        check("alerts are on")
        open(R.string.alerts_diagnostics, R.string.diagnostics_title)
        check("diagnostics")
        back()
        back()
        open(R.string.key_yours, R.string.key_title)
        check("key")
        back()
        open(R.string.updates_title, R.string.updates_title)
        check("updates")
        back()
        open(R.string.about_title, R.string.about_title)
        check("about")
        open(R.string.libraries_title, R.string.libraries_title)
        check("libraries")
        back()
        open(R.string.about_licence)
        check("licence")
    }

    /** Android draws no shader with the processor, and the sky behind the weather has one. */
    private fun drawnLikeOnAPhone(test: () -> Unit) {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        try {
            test()
        } finally {
            System.clearProperty("robolectric.pixelCopyRenderMode")
        }
    }

    /** With the largest letters that the app offers, on top of the size of the [phone]. */
    private fun checkTexts(phone: Float) {
        RuntimeEnvironment.setFontScale(phone)
        val size = FontSize.VeryLarge
        runBlocking { Settings(context.settings).setFontSize(size) }
        val scale = size.scale(phone)
        walk { page ->
            compose.assertPageFits(page)
            // The labels of the tabs have a limit of their own.
            assertEquals(page, emptySet<Float>(), compose.fontScales() - setOf(scale, min(scale, 1.6f)))
            // The globe has no title that one can see. Its picture says what the page is.
            val hasTitle = isThere(isHeading()) || isThere(isDialog()) || isThere(hasContentDescription(text(R.string.globe_name)))
            assertTrue("$page does not say what it is", hasTitle)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every page can be used on the smallest phone with large letters`() = checkTexts(1f)

    @Test
    @Config(qualifiers = "w320dp-h568dp-night")
    fun `every page can be used on the smallest phone with the largest letters`() = checkTexts(2f)

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every page can be used on the smallest phone with large letters in Chinese`() = checkTexts(1f)

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `every page can be used on the smallest phone with the largest letters in Chinese`() = checkTexts(2f)

    @Test
    @Config(qualifiers = "w411dp-h4000dp")
    fun `every page is readable in the light theme`() = drawnLikeOnAPhone { walk { compose.assertTextsAreReadable(it) } }

    @Test
    @Config(qualifiers = "w411dp-h4000dp-night")
    fun `every page is readable in the dark theme`() = drawnLikeOnAPhone { walk { compose.assertTextsAreReadable(it) } }

    @Test
    @Config(qualifiers = "w411dp-h900dp")
    fun `a screen reader begins with the title of every page and ends with the tabs`() {
        listen(context)
        val tabs = Tab.entries.map { text(it.label) }
        walk { page ->
            if (isThere(isDialog())) return@walk
            val order = compose.readingOrder()
            assertEquals("$page: $order", tabs, order.takeLast(tabs.size))
            val title = compose.onAllNodes(isHeading() or hasContentDescription(text(R.string.globe_name))).fetchSemanticsNodes()
                .minBy { it.positionInRoot.y }.spoken()
            // Only the buttons beside the title may come before it.
            assertTrue("$page: '$title' is not at the beginning of $order", title in order.take(3))
        }
    }
}
