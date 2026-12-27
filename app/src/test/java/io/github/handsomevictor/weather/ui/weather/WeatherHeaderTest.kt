package io.github.handsomevictor.weather.ui.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first line of the page on the smallest phone, with all sizes of the letters. Its bars leave about 430 dp for the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherHeaderTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private val name = resources.getString(R.string.place_current)
    private lateinit var view: View
    private var title by mutableStateOf("")
    private var fontScale by mutableFloatStateOf(1f)
    private var places by mutableIntStateOf(1)
    private var content by mutableStateOf<WeatherContent>(WeatherContent.Loading)

    /** Drawn by the page itself: Robolectric's copy of the screen sometimes still shows the page before. */
    private fun picture(title: String): Bitmap {
        this.title = title
        compose.waitForIdle()
        return createBitmap(view.width, view.height).also { compose.runOnIdle { view.draw(Canvas(it)) } }
    }

    private fun Bitmap.row(y: Int) = IntArray(width).also { getPixels(it, 0, width, 0, y, width, 1) }

    /** The highest row with a part of a letter, without the bars and dots that are there anyway. */
    private fun firstRowOf(title: String): Int? {
        val (without, with) = picture("") to picture(title)
        return (0 until with.height).firstOrNull { !with.row(it).contentEquals(without.row(it)) }
    }

    private fun check() {
        val now = Instant.parse("2026-12-23T07:17:00Z")
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
        val page = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!.let {
            // The longest description.
            val hail = resources.getString(R.string.weather_thunderstorm_hail)
            it.copy(summary = it.summary?.replaceBefore(" · ", hail))
        }
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) {
                    WeatherPager((1L..places).toList(), remember { OpenPlace() }, onOpenPlaces = {}) { _, _, away ->
                        PlacePage(WeatherState(null, title, "Updated 08:17", content), onRefresh = {}, away = away)
                    }
                }
            }
        }
        val wrong = mutableListOf<String>()
        for (count in listOf(1, 4)) for (state in listOf(WeatherContent.Loaded(page), WeatherContent.Loading, WeatherContent.NeedsLocation, WeatherContent.Problem(R.string.problem_no_connection))) for (percent in 85..200 step 5) {
            places = count
            fontScale = percent / 100f
            content = state
            val where = "$count places, $percent %, ${state::class.simpleName}"
            val top = firstRowOf(name)
            val dots = compose.onAllNodes(hasContentDescription(resources.getString(R.string.places_position, 1, count))).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.bottom ?: 0f
            if (top == null || top < dots + 2) wrong += "$where: from $top"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    @Config(qualifiers = "w320dp-h430dp")
    fun `the name is below the dots`() = check()

    @Test
    @Config(qualifiers = "zh-w320dp-h430dp")
    fun `the name is below the dots in Chinese`() = check()
}
