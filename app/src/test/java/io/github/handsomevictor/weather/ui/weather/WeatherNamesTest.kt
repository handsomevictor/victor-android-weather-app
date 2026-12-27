package io.github.handsomevictor.weather.ui.weather

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/** The longest names of the list of cities, in the title of the weather page on the smallest phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherNamesTest {
    @get:Rule
    val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private var title by mutableStateOf("")
    private var fontScale by mutableStateOf(1f)

    /** What stands below the name when the phone is in another time zone and has no connection. */
    private val subtitle = listOf(
        resources.getString(R.string.weather_local_time, "07:33"), resources.getString(R.string.weather_updated, "07:32"),
        resources.getString(R.string.weather_offline),
    ).joinToString(" · ")

    private fun show(): WeatherPage {
        val now = Instant.parse("2026-12-23T07:17:00Z")
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
        val page = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), resources)!!
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) {
                    WeatherPager(listOf(HERE), remember { OpenPlace() }, onOpenPlaces = {}) { _, _, away ->
                        PlacePage(WeatherState(null, title, subtitle, WeatherContent.Loaded(page)), onRefresh = {}, away = away)
                    }
                }
            }
        }
        return page
    }

    /** Also of a text that is below the end of the screen: a very long name in very large letters needs all of it. */
    private fun bounds(text: String): Rect = compose.onNodeWithText(text).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun scrollTo(pixels: Float) {
        val page = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNode()
        page.config[SemanticsActions.ScrollBy].action!!(0f, pixels - page.config[SemanticsProperties.VerticalScrollAxisRange].value())
        compose.waitForIdle()
    }

    private fun check(columns: List<Int>) {
        val all = File("src/main/assets/cities.tsv").readLines().map { it.split('\t') }.flatMap { city -> columns.flatMap { city[it].split('|') } }.distinct()
        val names = all.sortedByDescending { it.length }.take(8) +
            // These cannot be broken.
            all.sortedByDescending { name -> name.split(' ', '-').maxOf { it.length } }.take(6) + "Saint-Remy-en-Bouzemont-Saint-Genest-et-Isson"
        val page = show()
        for (scale in listOf(1f, 1.3f, 2f)) for (name in names) {
            fontScale = scale
            title = name
            scrollTo(0f)
            compose.assertPageFits("$name at $scale")
            val buttons = compose.onNodeWithContentDescription(resources.getString(R.string.places_add)).fetchSemanticsNode().boundsInRoot
            assertTrue("$name at $scale, on the screen", bounds(name).top >= 0)
            assertTrue("$name at $scale, beside the buttons", bounds(name).right <= buttons.left)
            assertTrue("$name at $scale, above the time", bounds(name).bottom <= bounds(subtitle).top && bounds(subtitle).bottom <= bounds(page.temperature).top)

            scrollTo(100_000f)
            assertTrue("$name at $scale, on the screen", bounds(name).top >= 0)
            assertTrue("$name at $scale, above the small number", bounds(name).bottom <= bounds(page.temperature).top + 1)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `the longest names are complete`() = check(columns = listOf(1, 2))

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `the longest names are complete in Chinese`() = check(columns = listOf(3))
}
