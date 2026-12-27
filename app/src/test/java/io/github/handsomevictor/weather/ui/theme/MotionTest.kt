package io.github.handsomevictor.weather.ui.theme

import android.os.Looper
import android.provider.Settings
import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.coroutines.ContinuationInterceptor

/** Without a Compose rule, because that one brings its own clock with its own scale. */
@RunWith(RobolectricTestRunner::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MotionTest {
    /** For every frame: what our own animations see, and what the animations of Compose see. */
    private val frames = mutableListOf<Pair<Boolean, Float?>>()

    private fun launch() = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
        activity.setContent {
            AppTheme {
                val reduced = LocalReduceMotion.current
                val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
                SideEffect { frames += reduced to scale?.scaleFactor }
            }
        }
    }.also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * Robolectric empties the main looper after every test. When work of Compose is in it at that moment, the dispatcher of Compose,
     * which lives as long as the process, waits for it for ever, and nothing is drawn a second time. So this does what was thrown away.
     */
    @Before
    fun wakeCompose() {
        val dispatcher = AndroidUiDispatcher.Main[ContinuationInterceptor] as AndroidUiDispatcher
        val waiting = AndroidUiDispatcher::class.java.getDeclaredField("dispatchCallback").apply { isAccessible = true }.get(dispatcher)
        (waiting as Runnable).run()
        (waiting as Choreographer.FrameCallback).doFrame(System.nanoTime())
    }

    /** Nobody is told, like an app in the background: Android tells it 10 seconds later. */
    private fun setScale(scale: Float) {
        Settings.Global.putFloat(ApplicationProvider.getApplicationContext<WeatherApp>().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    /** Runs first. Without [wakeCompose], the next test fails. */
    @Test
    fun `a break in the middle of some work`() {
        var isDone = false
        CoroutineScope(AndroidUiDispatcher.Main).launch { isDone = true }
        assertFalse(isDone)
    }

    @Test
    fun `a change in the settings counts as soon as the user comes back`() {
        launch().use { scenario ->
            assertEquals(false to 1f, frames.last())
            for (scale in listOf(0f, 0.5f, 0f, 1f)) {
                scenario.moveToState(Lifecycle.State.CREATED)
                setScale(scale)
                scenario.moveToState(Lifecycle.State.RESUMED)
                idle()
                assertEquals((scale == 0f) to scale, frames.last())
            }
        }
    }

    @Test
    fun `the first frame of a new page has it too`() {
        setScale(0f)
        launch().use { assertEquals(true to 0f, frames.first()) }
    }
}
