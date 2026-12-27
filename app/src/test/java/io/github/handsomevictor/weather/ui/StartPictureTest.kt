package io.github.handsomevictor.weather.ui

import android.app.Activity
import android.app.Application
import android.app.Application.ActivityLifecycleCallbacks
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.view.children
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.holdFirstPicture
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.ui.alerts.PlaceAlertsState
import io.github.handsomevictor.weather.ui.alerts.WithPlaceAlerts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class StartPictureTest {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    /** True when Android would now replace its start picture with the window. */
    private fun Activity.draws() = !window.decorView.viewTreeObserver.dispatchOnPreDraw()

    /** The texts in the window at this moment, also in the middle of a frame. */
    private fun View.texts(): List<SemanticsNode> = when (this) {
        is RootForTest -> semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).filter { SemanticsProperties.Text in it.config }
        is ViewGroup -> children.flatMap { it.texts() }.toList()
        else -> emptyList()
    }

    /**
     * What [read] finds in the texts of every picture that is ready, until one replaces the picture of Android. That one is the last.
     * Those before it could be the first too, on a phone that is faster or slower than this test.
     */
    private fun <T : Any> startPictures(read: (SemanticsNode) -> T): List<List<T>> {
        val pictures = mutableListOf<List<T>>()
        var isShown = false
        // Nothing is really drawn here. Android would do it when nobody objects.
        fun look(activity: Activity) {
            if (isShown) return
            pictures += activity.window.decorView.texts().map(read)
            isShown = activity.draws()
        }
        val watcher = object : ActivityLifecycleCallbacks by unused() {
            override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                // The first chance to draw.
                activity.window.decorView.viewTreeObserver.addOnGlobalLayoutListener { look(activity) }
            }
        }
        val app = context
        app.registerActivityLifecycleCallbacks(watcher)
        ActivityScenario.launch(MainActivity::class.java).use { window ->
            compose.waitUntil(10_000) {
                window.onActivity(::look)
                isShown
            }
        }
        app.unregisterActivityLifecycleCallbacks(watcher)
        return pictures
    }

    @Test
    fun `the first picture of the app has a page above its tabs`() {
        val first = startPictures { it.config[SemanticsProperties.Text].single().text }.last()
        // Nobody has allowed the location in this test, so the page asks for it.
        assertTrue("$first", first.containsAll(listOf("Weather", context.getString(R.string.location_question))))
    }

    @Test
    fun `the first picture of the app has the letters that the user has chosen`() {
        val settings = Settings(context.settings)
        runBlocking { settings.setFontSize(FontSize.VeryLarge) }
        val sizes = startPictures { it.textLayout().layoutInput.density.fontScale }
        // The store lives as long as the test process.
        runBlocking { settings.setFontSize(FontSize.Standard) }
        assertEquals("$sizes", setOf(1.3f), sizes.flatten().toSet())
    }

    private inline fun <reified T : Any> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> null } as T

    @Test
    fun `the first picture waits for the saved alerts and for the weather`() {
        var alerts by mutableStateOf<PlaceAlertsState?>(null)
        var hasWeather by mutableStateOf(false)
        val picture = StartPicture()
        ActivityScenario.launch(ComponentActivity::class.java).use { app ->
            app.onActivity {
                it.setContent {
                    CompositionLocalProvider(LocalStartPicture provides picture) {
                        Column {
                            Text("Tabs")
                            WithPlaceAlerts(alerts, onOpen = {}) {
                                StartPictureUntil(hasWeather)
                                if (hasWeather) Text("Page")
                            }
                        }
                    }
                }
            }
            compose.mainClock.autoAdvance = false
            fun isThere(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
            /** Whether the page was there at the end. In no frame may the window be drawn without it. */
            fun afterFrames(): Boolean = List(5) {
                compose.mainClock.advanceTimeByFrame()
                assertEquals("frame $it", !isThere("Page"), picture.isWaited)
                isThere("Page")
            }.last()
            assertEquals(false, afterFrames())
            assertEquals(true, isThere("Tabs"))
            alerts = PlaceAlertsState(emptyMap(), Instant.EPOCH)
            assertEquals("the weather is not there yet", false, afterFrames())
            hasWeather = true
            assertEquals(true, afterFrames())
        }
    }

    @Test
    fun `a page that never comes does not keep the user out`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        activity.holdFirstPicture(atMostMillis = 1_000) { false }
        // The time before the first picture could be drawn does not count.
        SystemClock.sleep(5_000)
        assertEquals(false, activity.draws())
        SystemClock.sleep(999)
        assertEquals(false, activity.draws())
        SystemClock.sleep(1)
        assertEquals(true, activity.draws())
    }
}
