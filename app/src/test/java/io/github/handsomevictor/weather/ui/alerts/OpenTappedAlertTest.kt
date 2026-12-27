package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import io.github.handsomevictor.weather.ui.navigation.AlertSettingsRoute
import io.github.handsomevictor.weather.ui.navigation.ClimateRoute
import io.github.handsomevictor.weather.ui.navigation.GlobeRoute
import io.github.handsomevictor.weather.ui.navigation.NavigationState
import io.github.handsomevictor.weather.ui.navigation.SettingsRoute
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.navigation.WeatherRoute
import io.github.handsomevictor.weather.ui.navigation.rememberNavigationState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpenTappedAlertTest {
    @get:Rule
    val compose = createComposeRule()

    private var tapped by mutableStateOf<String?>(null)
    private lateinit var navigation: NavigationState

    /** The pages that were on top of each other, for every time that the app was drawn. */
    private val drawn = mutableListOf<List<Any>>()

    private fun show() = compose.setContent {
        navigation = rememberNavigationState()
        OpenTappedAlert(tapped, navigation) { tapped = null }
        val entries = navigation.entries(
            entryProvider<NavKey> {
                entry<WeatherRoute> { Text("home") }
                entry<AlertRoute> { Text(it.id) }
                entry<SettingsRoute> { Text("settings") }
                entry<AlertSettingsRoute> { Text("alerts") }
                entry<ClimateRoute> {}
                entry<GlobeRoute> {}
            },
        )
        drawn += entries.map { it.contentKey }
        entries.last().Content()
    }

    private fun pages() = compose.runOnIdle { drawn.last().map { it.toString() } }

    @Test
    fun `an app that was not running shows the alert in its first frame`() {
        tapped = "a"
        show()
        compose.waitForIdle()
        assertEquals("never the home page alone", emptyList<Any>(), drawn.filter { it.size < 2 })
        assertEquals(null, tapped)
        compose.runOnIdle { navigation.back() }
        assertEquals(1, pages().size)
        assertEquals(Tab.Weather, navigation.selectedTab)
    }

    @Test
    fun `back leads to the home page, wherever the user was`() {
        show()
        compose.runOnIdle { navigation.select(Tab.Settings); navigation.open(AlertSettingsRoute) }
        compose.runOnIdle { tapped = "a" }
        assertEquals(2, pages().size)
        assertEquals(Tab.Weather, navigation.selectedTab)
        compose.runOnIdle { navigation.back() }
        assertEquals(1, pages().size)
        // The other tab still has its page.
        compose.runOnIdle { navigation.select(Tab.Settings) }
        assertEquals(3, pages().size)
    }

    @Test
    fun `the next alert takes the place of the one before, and the same one can be tapped again`() {
        show()
        for (id in listOf("a", "b", "b")) {
            compose.runOnIdle { tapped = id }
            assertEquals(id, 2, pages().size)
            assertEquals(id, null, tapped)
        }
        compose.runOnIdle { navigation.back() }
        compose.runOnIdle { tapped = "b" }
        assertEquals(2, pages().size)
    }
}
