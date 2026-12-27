package io.github.handsomevictor.weather.ui.climate

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateTestBase
import io.github.handsomevictor.weather.ui.places.PlaceSearchModel
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.util.Locale
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Choosing a place for the climate page, with a real database and the shared search. */
@RunWith(RobolectricTestRunner::class)
class ClimatePlacesScreenTest : ClimateTestBase() {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val chosen by lazy { ClimatePlaces(database.climate(), places.all, finder, clock, places::translateNames) }
    private val model by lazy { ClimatePlacesViewModel(chosen, climates) }
    private val search by lazy { PlaceSearchModel(places) }
    private val paris = place("Paris")
    private val rome = place("Rome", GridPoint.of(41.9, 12.5))
    private var left = 0

    @After
    fun stopModels() = end(scope, model, search)

    private fun show(replaces: GridPoint? = null) = compose.setContent {
        AppTheme(dark = true) { ClimatePlacesScreen(replaces, onBack = { left++ }, model, search) }
    }

    private fun shown(): List<Pair<String, Int>> {
        var result = emptyList<Pair<String, Int>>()
        test { result = chosen.shown.first().map { it.place.name to it.slot } }
        return result
    }

    /** The models wait for the database, and go on when the main thread is free. */
    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun tap(text: String) {
        waitUntil { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).performClick()
    }

    @Test
    fun `a city from the search takes a column of its own, and is not saved`() {
        test { chosen.open(paris) }
        show()
        compose.onNode(hasSetTextAction()).performTextInput("Rio de")
        tap("Rio de Janeiro")
        waitUntil { left == 1 }
        assertEquals(listOf("Paris" to 0, "Rio de Janeiro" to 1), shown())
        test { assertEquals(emptyList<Any>(), places.all.first()) }
    }

    @Test
    fun `a place that was looked at takes the column of another one, and one on the page cannot be chosen again`() {
        test {
            chosen.open(rome)
            chosen.open(paris)
        }
        show(replaces = paris.point)
        tap("Paris")
        compose.onNodeWithText("On the page").assertExists()
        assertEquals(0, left)
        tap("Rome")
        waitUntil { left == 1 }
        assertEquals(listOf("Rome" to 0), shown())
    }

    @Test
    @Config(qualifiers = "zh")
    fun `the list has its names in the language of the app, also when no other page has asked for that`() {
        test {
            places.add(finder.known("Tokyo", Locale.ENGLISH).first())
            chosen.look(rome)
            chosen.look(places.all.first().single())
        }
        language = Locale.CHINESE
        show()
        waitUntil { listOf("东京", "罗马").all { compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() } }
        compose.onNodeWithText("Tokyo").assertDoesNotExist()
        compose.onNodeWithText("Rome").assertDoesNotExist()
    }
}
