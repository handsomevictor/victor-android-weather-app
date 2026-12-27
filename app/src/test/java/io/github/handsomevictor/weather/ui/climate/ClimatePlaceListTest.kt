package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.ui.LongNames
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.places.SearchResults
import io.github.handsomevictor.weather.ui.places.SearchState
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What "Choose a place" shows: the places that the user knows, and the ones that were found. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClimatePlaceListTest {
    @get:Rule
    val compose = createComposeRule()

    private fun point(index: Int) = GridPoint.of(48.86 + index, 2.29)

    private fun checkNames(names: List<String>, region: String, country: String) {
        val places = names.mapIndexed { i, name -> Place(0, false, name, region, country, null, "Europe/Paris", point(i)) }
        val found = names.mapIndexed { i, name -> FoundPlace(name, region, country, "FR", null, point(i), i + 1L, language = "en") }
        var scale by mutableStateOf(1.3f)
        var isSearching by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AppTheme(dark = true) {
                    if (isSearching) SearchResults(SearchState("a", found), onChosen = {}, isChosen = { it.geonamesId == 1L })
                    else Column { PlaceList("Already looked at", places, onPage = setOf(point(1)), onChoose = {}) }
                }
            }
        }
        for (search in listOf(false, true)) for (next in listOf(1f, 1.3f, 2f)) {
            isSearching = search
            scale = next
            compose.assertPageFits("search $search, at $next")
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h2400dp")
    fun `the longest names of the list fit on the smallest phone`() =
        checkNames(LongNames.english, "Autonomous Region in Muslim Mindanao", "South Georgia and the South Sandwich Islands")

    @Test
    @Config(qualifiers = "zh-w320dp-h2400dp")
    fun `the longest Chinese names of the list fit on the smallest phone`() = checkNames(LongNames.chinese, "圣克里斯托瓦尔省", "圣文森特和格林纳丁斯")

    @Test
    fun `a place on the page cannot be chosen again`() {
        val places = listOf("Paris", "Rome").mapIndexed { i, name -> Place(0, false, name, null, "Europe", null, "Europe/Paris", point(i)) }
        val events = mutableListOf<String>()
        compose.setContent { AppTheme(dark = true) { PlaceList("Already looked at", places, setOf(point(0))) { events += it.name } } }
        compose.onNodeWithText("Paris").assertHasNoClickAction()
        compose.onNodeWithText("Rome").assertHasClickAction().performClick()
        assertEquals(listOf("Rome"), events)
    }
}
