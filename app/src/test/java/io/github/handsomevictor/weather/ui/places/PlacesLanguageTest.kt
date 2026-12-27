package io.github.handsomevictor.weather.ui.places

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.ui.assertFollowsLanguage
import io.github.handsomevictor.weather.ui.navigation.BottomBar
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.showUntilLanguageChanges
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** The user changes the language while a page is open. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h800dp")
class PlacesLanguageTest : RepositoryTestBase() {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var model: PlacesViewModel
    private lateinit var search: PlaceSearchModel

    @Before
    fun startModels() {
        val context: Context = ApplicationProvider.getApplicationContext()
        model = PlacesViewModel(places, weather, newRefresher(context), OpenPlace(), Settings(context.settings), clock, scope)
        search = PlaceSearchModel(places)
        runBlocking { for (name in listOf("Tokyo", "Cairo")) places.add(finder.known(name, Locale.ENGLISH).first()) }
    }

    @After
    fun stopModels() = end(scope, model, search)

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `the message after a place was deleted`() {
        val changeLanguage = compose.showUntilLanguageChanges { PlacesScreen(onBack = {}, model, search) }
        waitFor("Tokyo")
        compose.onNode(hasText("Tokyo")).performTouchInput { swipeLeft() }
        waitFor("Tokyo was deleted")
        changeLanguage()
        waitFor("已删除 Tokyo")
        waitFor("撤销")
    }

    @Test
    fun `the places that were found`() {
        val changeLanguage = compose.showUntilLanguageChanges { PlacesScreen(onBack = {}, model, search) }
        compose.onNode(hasSetTextAction()).performTextInput("Osaka")
        waitFor("Japan")
        changeLanguage()
        waitFor("大阪")
        waitFor("日本")
    }

    @Test
    fun `the list with its actions`() {
        val items = listOf(HERE to "", 1L to "Tokyo", 2L to "Cairo")
            .map { (key, name) -> PlaceItem(key, eiffelTower, name, "Region", "Country", "$key°", WeatherCondition.Overcast) }
        compose.assertFollowsLanguage {
            PlacesList(items, onOpen = {}, onDelete = {}, onMove = { _, _ -> }, mayFindPhone = false, onFindPhone = {})
        }
    }

    @Test
    fun `the tabs`() = compose.assertFollowsLanguage { BottomBar(Tab.Weather, onSelect = {}, news = Tab.Settings) }
}
