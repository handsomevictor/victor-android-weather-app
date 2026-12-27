package io.github.handsomevictor.weather.ui.components

import android.Manifest
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class PermissionsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val answers = mutableListOf<Boolean>()

    /** Android, which answers after some time. Returns what the app has opened then. */
    private fun ask(isGranted: Boolean, after: Duration, noes: IntRange = 0..0): Intent? {
        // Android wants an explanation after the first no, and not any more after the second.
        fun said(count: Int) = shadowOf(compose.activity.packageManager).setShouldShowRequestPermissionRationale(PERMISSION, count == 1)
        said(noes.first)
        var ask = {}
        val phone = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                    SystemClock.sleep(after.toMillis())
                    said(noes.last)
                    dispatchResult(requestCode, isGranted)
                }
            }
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides phone) {
                ask = rememberPermissionQuestion(PERMISSION) { answers += it }
            }
        }
        compose.runOnUiThread { ask() }
        compose.waitForIdle()
        return shadowOf(compose.activity).nextStartedActivity
    }

    @Test
    fun `somebody who has closed the question or said no stays in the app`() {
        assertNull(ask(isGranted = false, after = Duration.ofMillis(1_100)))
        assertEquals(listOf(false), answers)
    }

    @Test
    fun `the first no is an answer, however fast it comes`() {
        assertNull(ask(isGranted = false, after = Duration.ofMillis(300), noes = 0..1))
    }

    @Test
    fun `the second no is an answer too`() {
        assertNull(ask(isGranted = false, after = Duration.ofMillis(300), noes = 1..2))
    }

    @Test
    fun `the settings open when Android does not ask any more`() {
        val opened = ask(isGranted = false, after = Duration.ofMillis(800), noes = 2..2)!!
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.action)
        assertEquals("package:${compose.activity.packageName}", opened.dataString)
    }

    @Test
    fun `nothing opens after a yes`() {
        assertNull(ask(isGranted = true, after = Duration.ZERO))
        assertEquals(listOf(true), answers)
    }

    private companion object {
        const val PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION
    }
}
