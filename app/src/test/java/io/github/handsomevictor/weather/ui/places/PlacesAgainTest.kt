package io.github.handsomevictor.weather.ui.places

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.ui.navigation.NavigationState
import io.github.handsomevictor.weather.ui.navigation.Pages
import io.github.handsomevictor.weather.ui.navigation.PlacesRoute
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.navigation.WeatherRoute
import io.github.handsomevictor.weather.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page of the places slides out for a moment. Who opens it again in that moment gets the same page back. It must work as a new one. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h800dp")
class PlacesAgainTest : RepositoryTestBase() {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val navigation = NavigationState(mutableStateOf(Tab.Weather), Tab.entries.associateWith { NavBackStack(it.route) })
    private lateinit var model: PlacesViewModel
    private lateinit var search: PlaceSearchModel

    @Before
    fun startModels() {
        val context: Context = ApplicationProvider.getApplicationContext()
        model = PlacesViewModel(places, weather, newRefresher(context), OpenPlace(), Settings(context.settings), clock, scope)
        search = PlaceSearchModel(places)
        compose.setContent {
            AppTheme(dark = false) {
                val entries = navigation.entries(
                    entryProvider<NavKey>(fallback = { NavEntry(it) {} }) {
                        entry<WeatherRoute> { Text("Weather page") }
                        entry<PlacesRoute> { PlacesScreen(navigation::back, model, search) }
                    },
                )
                Pages(entries, navigation::step, navigation::back)
            }
        }
        compose.runOnIdle { navigation.open(PlacesRoute) }
        waitFor("Places")
    }

    @After
    fun stopModels() = end(scope, model, search)

    private fun isThere(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = compose.waitUntil(10_000) { isThere(text) }

    private fun openAgainWhileItLeaves(leave: () -> Unit) {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        leave()
        compose.mainClock.advanceTimeBy(80)
        check(isThere("Places") && isThere("Weather page")) { "The page does not slide out" }
        compose.runOnUiThread { navigation.open(PlacesRoute) }
        compose.mainClock.advanceTimeBy(80)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        check(isThere("Places") && !isThere("Weather page")) { "The page is not back" }
    }

    @Test
    fun `it can be left again`() {
        openAgainWhileItLeaves { compose.onNode(hasContentDescription("Back")).performClick() }
        compose.onNode(hasContentDescription("Back")).performClick()
        waitFor("Weather page")
    }

    @Test
    fun `it is empty, and a place can be added`() {
        compose.onNode(hasSetTextAction()).performTextInput("Cairo")
        waitFor("Egypt")
        openAgainWhileItLeaves { compose.onNode(hasContentDescription("Back")).performClick() }
        assertFalse(isThere("Cairo") || isThere("Egypt"))
        compose.onNode(hasSetTextAction()).performTextInput("Osaka")
        waitFor("Japan")
        compose.onNode(hasText("Japan")).performClick()
        waitFor("Weather page")
    }
}
