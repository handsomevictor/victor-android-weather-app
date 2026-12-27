package io.github.handsomevictor.weather.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.view.View
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.Locale

/** Which place the launcher asks the app to open. */
@RunWith(RobolectricTestRunner::class)
class WidgetTapTest : RepositoryTestBase() {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `a tap opens the place that the widget shows`() = test {
        val widgets = Widgets(context, places, weather, database.refreshLog(), Settings(context.settings), clock)
        context.bindWidget(WidgetKind.Clock, ID)
        suspend fun tapped(): Long? {
            widgets.update()
            shadowOf(AppWidgetManager.getInstance(context)).getViewFor(ID).findViewById<View>(android.R.id.background).performClick()
            return shadowOf(context).nextStartedActivity.widgetPlace()
        }
        assertEquals("without any place", HERE, tapped())
        val saved = places.add(finder.known("Tokyo", Locale.ENGLISH).first()) as AddResult.Added
        assertEquals(saved.id, tapped())
        // Where the phone is comes first.
        phoneIsAt(eiffelTower)
        assertEquals(HERE, tapped())
    }

    private companion object {
        const val ID = 7
    }
}
