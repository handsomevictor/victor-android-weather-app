package io.github.handsomevictor.weather.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers

/**
 * Android refuses a widget with too large pictures, and it takes the screen that the phone had when it was started. After the user has chosen a
 * higher resolution, the app cannot know that number. It has to go on, with smaller pictures.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [WidgetMemoryTest.StrictManager::class])
class WidgetMemoryTest : RepositoryTestBase() {
    /** A home screen with one large widget. */
    @Implements(AppWidgetManager::class)
    class StrictManager {
        @Implementation
        fun getAppWidgetIds(provider: ComponentName) = if (provider.className == WidgetKind.Clock.provider.name) intArrayOf(ID) else intArrayOf()

        @Implementation
        fun getAppWidgetOptions(@Suppress("UNUSED_PARAMETER") appWidgetId: Int) =
            Bundle().apply { putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(259f, 356f), SizeF(570f, 200f))) }

        @Implementation
        fun updateAppWidget(@Suppress("UNUSED_PARAMETER") appWidgetId: Int, views: RemoteViews) {
            val used = ReflectionHelpers.callInstanceMethod<Number>(views, "estimateTotalBitmapMemoryUsage").toLong()
            sizes += used
            require(used <= allowed) { "RemoteViews for widget update exceeds maximum bitmap memory usage (used: $used, max: $allowed)" }
            shown = views
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val widgets by lazy { Widgets(context, places, weather, database.refreshLog(), Settings(context.settings), clock) }

    @Before
    fun prepare() = test {
        sizes.clear()
        shown = null
        allowed = Long.MAX_VALUE
        context.settings.edit { it.clear() }
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
    }

    @Test
    fun `when Android refuses the pictures, the widget comes with smaller ones`() = test {
        widgets.update()
        val sharp = sizes.single()
        sizes.clear()
        allowed = sharp * 2 / 3
        widgets.update()
        assertTrue("$sizes", sizes.size in 2..3 && sizes.last() <= allowed)
        val temperature = shown!!.apply(context, FrameLayout(context)).findViewById<TextView>(R.id.widget_temperature)
        assertTrue("${temperature.text}", temperature.text.endsWith("°"))
    }

    @Test
    fun `when Android refuses every picture, the app goes on`() = test {
        allowed = 0L
        widgets.update()
        assertEquals("$sizes", 4, sizes.size)
        assertNull(shown)
    }

    private companion object {
        const val ID = 1
        val sizes = mutableListOf<Long>()
        var allowed = Long.MAX_VALUE
        var shown: RemoteViews? = null
    }
}
