package io.github.handsomevictor.weather.ui.trend

import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.data.repo.TrendRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.WeekTrend
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.nextRequest
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class TrendCardTest : RepositoryTestBase() {
    @get:Rule
    val compose = createComposeRule()

    private val monday = LocalDate.of(2027, 1, 4)
    private val loaded = TrendState.Loaded(
        listOf(1.9 to 7.6, -1.4 to -1.7, 0.4 to 0.2, null to -120.0)
            .mapIndexed { i, (temperature, precipitation) -> WeekTrend(monday.plusWeeks(i.toLong()), temperature, precipitation) },
    )
    private var state by mutableStateOf<TrendState>(loaded)
    private var units by mutableStateOf(Units())
    private var fontScale by mutableStateOf(1f)
    private var dark by mutableStateOf(false)
    private var retries = 0

    private fun showCard() = compose.setContent {
        val density = Density(LocalDensity.current.density, fontScale)
        CompositionLocalProvider(LocalUnits provides units, LocalDensity provides density) {
            AppTheme(dark) {
                val page = Modifier.fillMaxSize().background(AppTheme.colors.background).verticalScroll(rememberScrollState())
                Box(page.padding(Dimens.pagePadding)) {
                    TrendCard(state, isVisible = false, onRetry = { retries++ }, Modifier.testTag("card"))
                }
            }
        }
    }

    private fun descriptions() = compose.onAllNodes(hasContentDescription("usual", substring = true)).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].single().replace('\u2009', ' ') }

    @Test
    fun `every week is a sentence with a word for the direction`() {
        showCard()
        assertEquals(
            listOf(
                "January 4 – 10, 2 degrees Celsius warmer than usual, 8 millimeters more precipitation than usual",
                "January 11 – 17, 1 degree Celsius colder than usual, 2 millimeters less precipitation than usual",
                "January 18 – 24, as warm as usual, as much precipitation as usual",
                "January 25 – 31, 120 millimeters less precipitation than usual",
            ),
            descriptions(),
        )
    }

    @Test
    fun `the differences follow the units of the user`() {
        showCard()
        units = Units(temperature = TemperatureUnit.Fahrenheit, precipitation = PrecipitationUnit.Inches)
        compose.waitForIdle()
        assertEquals(
            listOf(
                "January 4 – 10, 3 degrees Fahrenheit warmer than usual, 0.3 inches more precipitation than usual",
                "January 11 – 17, 3 degrees Fahrenheit colder than usual, 0.1 inches less precipitation than usual",
                "January 18 – 24, 1 degree Fahrenheit warmer than usual, as much precipitation as usual",
                "January 25 – 31, 4.7 inches less precipitation than usual",
            ),
            descriptions(),
        )
    }

    @Test
    fun `the skeleton is as high as the trend`() {
        showCard()
        fun height() = compose.onNodeWithTag("card").getUnclippedBoundsInRoot().height
        val real = height()
        state = TrendState.Loading
        compose.waitForIdle()
        assertEquals(real, height())
    }

    @Test
    fun `a problem can be tried again, and without data there is no card`() {
        state = TrendState.Failed(FailureReason.NoConnection)
        showCard()
        compose.onNodeWithText("There is no internet connection.").assertExists()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
        state = TrendState.Nothing
        compose.waitForIdle()
        compose.onNodeWithTag("card").assertDoesNotExist()
    }

    /** The app handles a new language itself: the activity and its resources stay the same objects. */
    @Test
    fun `the weeks follow the language while the card is open`() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            AppTheme { TrendCard(loaded, isVisible = false, onRetry = {}) }
        }
        fun assertShown(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
        assertShown("+2° warmer")
        compose.runOnUiThread {
            val chinese = Configuration(view.resources.configuration).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
            @Suppress("DEPRECATION")
            view.resources.updateConfiguration(chinese, view.resources.displayMetrics)
            view.dispatchConfigurationChanged(chinese)
        }
        assertShown("+2° 偏暖")
        assertShown("1月4日至10日")
    }

    private fun checkTexts() {
        showCard()
        for (shown in listOf(loaded, TrendState.Failed(FailureReason.Paused))) for (scale in listOf(1f, 1.3f, 2f)) {
            state = shown
            fontScale = scale
            compose.assertPageFits("$shown at $scale")
        }
    }

    @Test
    fun `every text is complete`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `every text is complete on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every text is complete on the smallest phone in Chinese`() = checkTexts()

    @Test
    fun `every text is readable in both themes`() {
        showCard()
        for (shown in listOf(loaded, TrendState.Failed(FailureReason.Paused))) for (theme in listOf(true, false)) {
            state = shown
            dark = theme
            compose.assertTextsAreReadable("$shown, dark: $theme")
        }
    }

    /** With the model, the database and a web server. Only the address of the server is not the real one. */
    @Test
    fun `the source is asked when the card comes on the screen, not before`() {
        answers["/v1/seasonal"] = MockResponse(body = fixture("openmeteo/seasonal.json"))
        val trends = TrendRepository(database.seasonal(), http, server.url("/"), testJson, clock, Dispatchers.Default)
        runBlocking { phoneIsAt(eiffelTower) }
        val model = TrendViewModel(eiffelTower, trends, clock)
        val place = Place(1, isCurrentLocation = true, "Paris", null, null, null, "Europe/Paris", eiffelTower)
        compose.setContent {
            AppTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(2_000.dp))
                    LongTrendOf(place, Modifier.testTag("card"), model)
                }
            }
        }
        // Other threads read the database and send a request. This is enough time for one that should not be sent.
        repeat(20) {
            compose.waitForIdle()
            Thread.sleep(50)
        }
        assertEquals(0, server.requestCount)

        compose.onNodeWithTag("card").performScrollTo()
        val firstWeek = compose.onAllNodes(hasContentDescription("January 4", substring = true))
        compose.waitUntil(5_000) { firstWeek.fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, server.requestCount)
        assertEquals("/v1/seasonal", server.nextRequest().url.encodedPath)
    }
}
