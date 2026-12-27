package io.github.handsomevictor.weather.core

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLocaleManager

/**
 * Android ends the app in the background, and the user changes its language in the settings of Android.
 * The part of Android is played by [LocalesOfAndroid]. That it is true was seen on an emulator, see docs/api-notes.md.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [LocalesOfAndroid::class])
class WindowLanguageTest {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val locales = ApplicationProvider.getApplicationContext<Context>().getSystemService(LocaleManager::class.java)

    private fun tab(label: String) = compose.onNode(isSelectable() and hasText(label))

    /** The first picture also waits for the page, see StartPictureTest. Only after that it can be the language that it waits for. */
    private fun ActivityScenario<MainActivity>.waitForPage() = compose.waitUntil(10_000) {
        var question = ""
        onActivity { question = it.getString(R.string.location_question) }
        compose.onAllNodes(hasText(question)).fetchSemanticsNodes().isNotEmpty()
    }

    @Before
    fun forget() {
        LocalesOfAndroid.requests = 0
        LocalesOfAndroid.answers = true
    }

    /** The next window comes back in another language than the one of the app. */
    private fun changeTheLanguageWithoutAProcess(language: LocaleList, window: String = "zh") {
        locales.applicationLocales = language
        shadowOf(Looper.getMainLooper()).idle()
        RuntimeEnvironment.setQualifiers(window)
        LocalesOfAndroid.requests = 0
    }

    @Test
    fun `a window that comes back in an old language gets the language of the app`() {
        changeTheLanguageWithoutAProcess(LocaleList.forLanguageTags("en"))
        ActivityScenario.launch(MainActivity::class.java).use {
            tab("Settings").performClick()
            tab("Settings").assertIsSelected()
            compose.onNode(isSelectable() and hasText("设置")).assertDoesNotExist()
        }
    }

    @Test
    fun `the first picture waits for the language of the app`() {
        changeTheLanguageWithoutAProcess(LocaleList.forLanguageTags("en"))
        LocalesOfAndroid.answers = false
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.waitForPage()
            app.onActivity { assertTrue("a picture in the old language", it.window.decorView.viewTreeObserver.dispatchOnPreDraw()) }
            LocalesOfAndroid.answer()
            shadowOf(Looper.getMainLooper()).idle()
            tab("Settings").assertExists()
            app.onActivity { assertFalse("no picture at all", it.window.decorView.viewTreeObserver.dispatchOnPreDraw()) }
        }
    }

    @Test
    fun `the first picture does not wait for ever`() {
        changeTheLanguageWithoutAProcess(LocaleList.forLanguageTags("en"))
        LocalesOfAndroid.answers = false
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.waitForPage()
            app.onActivity { it.window.decorView.viewTreeObserver.dispatchOnPreDraw() }
            SystemClock.sleep(1_000)
            app.onActivity { assertFalse("no picture at all", it.window.decorView.viewTreeObserver.dispatchOnPreDraw()) }
        }
    }

    @Test
    fun `a window that comes back in an old language follows the phone again`() {
        changeTheLanguageWithoutAProcess(LocaleList.getEmptyLocaleList())
        ActivityScenario.launch(MainActivity::class.java).use { tab("Settings").assertExists() }
    }

    @Test
    fun `a window that only looks right gets the language, too, and does not wait for it`() {
        changeTheLanguageWithoutAProcess(LocaleList.getEmptyLocaleList(), window = "en-rGB")
        LocalesOfAndroid.answers = false
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.waitForPage()
            app.onActivity { assertFalse(it.window.decorView.viewTreeObserver.dispatchOnPreDraw()) }
        }
        assertEquals(1, LocalesOfAndroid.requests)
    }

    @Test
    fun `a window in the right language asks for nothing`() {
        changeTheLanguageWithoutAProcess(LocaleList.forLanguageTags("en-US"), window = "en-rUS")
        ActivityScenario.launch(MainActivity::class.java).use { tab("Settings").assertExists() }
        assertEquals(0, LocalesOfAndroid.requests)
    }
}

/**
 * Tells the language to the windows of the running process, each time that it is set. Windows without a process stay behind.
 * While [answers] is false it takes its time.
 */
@Implements(LocaleManager::class)
class LocalesOfAndroid : ShadowLocaleManager() {
    @Implementation
    override fun setApplicationLocales(packageName: String, locales: LocaleList) {
        super.setApplicationLocales(packageName, locales)
        requests++
        language = if (locales.isEmpty) systemLocales else locales
        if (answers) answer()
    }

    @Implementation
    override fun getSystemLocales(): LocaleList = LocaleList.forLanguageTags("en")

    companion object {
        var requests = 0
        var answers = true
        private var language = LocaleList.getEmptyLocaleList()

        fun answer() {
            val new = Configuration(RuntimeEnvironment.getApplication().resources.configuration).apply { setLocales(language) }
            Handler(Looper.getMainLooper()).post {
                Stage.entries.flatMap(ActivityLifecycleMonitorRegistry.getInstance()::getActivitiesInStage).forEach { window ->
                    window.resources.updateConfiguration(new, window.resources.displayMetrics)
                    window.onConfigurationChanged(new)
                    window.window.decorView.dispatchConfigurationChanged(new)
                }
            }
        }
    }
}
