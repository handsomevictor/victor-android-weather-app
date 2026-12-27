package io.github.handsomevictor.weather.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Instant

/** What a widget shows after a tap on an option in the settings. */
@RunWith(RobolectricTestRunner::class)
class WidgetsAndSettingsTest : RepositoryTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = Settings(context.settings)
    private val widgets by lazy { Widgets(context, places, weather, database.refreshLog(), settings, clock) }
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val model by lazy { SettingsViewModel(context, settings, widgets, scope) }

    @Before
    fun addWidget() = test {
        context.settings.edit { it.clear() }
        context.bindWidget(WidgetKind.Clock, ID)
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
    }

    @After
    fun stopModel() = end(scope, model)

    private suspend fun finish() = scope.coroutineContext.job.children.toList().joinAll()
    private fun widget(): View = shadowOf(AppWidgetManager.getInstance(context)).getViewFor(ID)
    private fun temperature() = widget().findViewById<TextView>(R.id.widget_temperature).text.toString()

    @Test
    fun `the widgets change to the new unit at once`() = test {
        val celsius = widgets.update()!!.temperature!!
        assertEquals(formatTemperature(celsius), temperature())
        model.setTemperatureUnit(TemperatureUnit.Fahrenheit)
        finish()
        assertEquals(TemperatureUnit.Fahrenheit, settings.units.first().temperature)
        assertEquals(formatTemperature(celsius, TemperatureUnit.Fahrenheit), temperature())
        model.setTemperatureUnit(TemperatureUnit.Celsius)
        finish()
        assertEquals(formatTemperature(celsius), temperature())
        assertEquals("nothing was asked for again", 1, server.requestCount)
    }

    @Test
    fun `the wind of the widgets has the new unit at once too`() = test {
        fun facts() = widget().visible().filter { it.id == R.id.widget_fact_text }.map { (it as TextView).text.toString() }
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_widget_details.json"))
        clock.time = Instant.ofEpochSecond(1_798_245_300)
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
        widgets.update()
        assertTrue(facts().toString(), "5 km/h" in facts())
        model.setWindUnit(WindUnit.MetersPerSecond)
        finish()
        assertTrue(facts().toString(), "1 m/s" in facts())
    }

    private companion object {
        const val ID = 7
    }
}
