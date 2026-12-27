package io.github.handsomevictor.weather

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager.GET_ACTIVITIES
import android.content.pm.PackageManager.PackageInfoFlags
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.notify.alertIntent
import io.github.handsomevictor.weather.ui.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** With two windows in one stack, going back shows the same page again instead of leaving the app. */
@RunWith(RobolectricTestRunner::class)
class OneWindowTest {
    @get:Rule
    val app = WholeApp()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val icon get() = context.packageManager.getLaunchIntentForPackage(context.packageName)!!

    /** When a notification has opened the app, its icon has another intent. Without this, Android starts a second one. */
    @Test
    fun `Android gives a new intent to the window that is already there`() {
        val windows = context.packageManager.getPackageInfo(context.packageName, PackageInfoFlags.of(GET_ACTIVITIES.toLong())).activities!!
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, windows.single { it.name == MainActivity::class.java.name }.launchMode)
    }

    private fun closesItself(intent: Intent, isAlone: Boolean): Boolean {
        val window = Robolectric.buildActivity(MainActivity::class.java, intent)
        shadowOf(window.get()).setIsTaskRoot(isAlone)
        window.create()
        return window.get().isFinishing.also { window.destroy() }
    }

    /** Above the app can be a page of Android, for example the one that asks for the location. Then the icon only brings that back. */
    @Test
    fun `a second window from the icon closes itself`() {
        assertEquals(true, closesItself(icon, isAlone = false))
        assertEquals(false, closesItself(icon, isAlone = true))
        assertEquals("It has something to show", false, closesItself(context.alertIntent("a"), isAlone = false))
    }
}
