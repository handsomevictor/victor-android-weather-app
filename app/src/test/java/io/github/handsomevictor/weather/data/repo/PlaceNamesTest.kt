package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.location.Position
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** The name of the current location: from the phone, or from the list of the app when the phone does not know it. */
@RunWith(RobolectricTestRunner::class)
class PlaceNamesTest : RepositoryTestBase() {
    private suspend fun find() = weather.refreshCurrentLocation(ForecastDetail.Full, background = true)
    private suspend fun here() = places.all.first().single()

    @Test
    fun `a phone without a service has the town in the area, without any connection`() = test {
        name = null
        answers.clear()
        find()
        assertEquals("Near Paris", here().name)
        language = Locale.CHINESE
        places.translateNames()
        assertEquals("巴黎附近", here().name)
    }

    /** The nearest town can be on the other side. With its country, the alerts of France would be gone. */
    @Test
    fun `near a border, a town in the area does not say which country it is`() = test {
        name = null
        position = Position(GridPoint.of(45.9237, 6.8694), uncertaintyKm = 0.1)
        find()
        assertEquals("Near Chamonix-Mont-Blanc", here().name)
        assertNull(here().country)
        assertNull(here().countryCode)
        assertEquals(listOf("74"), realZones.at(here().point, here().countryCode))
    }

    @Test
    fun `where no town is in the area, there is no name`() = test {
        name = null
        position = Position(GridPoint.of(-48.88, -123.39), uncertaintyKm = 0.1)
        find()
        assertEquals("", here().name)
    }

    @Test
    fun `the name from the phone takes the place of the town in the area, and not the other way round`() = test {
        val paris = name
        name = null
        find()
        assertEquals("Near Paris", here().name)
        name = paris
        find()
        assertEquals("Paris" to "FR", here().run { name to countryCode })
        name = null
        language = Locale.CHINESE
        places.translateNames()
        find()
        assertEquals("巴黎", here().name)
        name = PlaceName("Paris 7e", null, "法国", "FR")
        language = Locale.ENGLISH
        find()
        assertEquals("Paris 7e", here().name)
        name = null
        language = Locale.CHINESE
        places.translateNames()
        find()
        assertEquals("an exact name in another language is better than an area", "Paris 7e", here().name)
    }

    /** It costs battery and a connection. */
    @Test
    fun `the phone is asked for a name only when there is none, or after a move`() = test {
        repeat(3) { find() }
        assertEquals("once", 1, askedForNames.size)
        position = Position(GridPoint.of(48.8606, 2.2976), uncertaintyKm = 0.1)
        find()
        assertEquals("a few hundred meters", 1, askedForNames.size)
        position = Position(GridPoint.of(48.8049, 2.1204), uncertaintyKm = 0.1)
        name = PlaceName("Versailles", "Île-de-France", "France", "FR")
        find()
        assertEquals("Versailles", here().name)
        assertEquals("another town", 2, askedForNames.size)
    }

    @Test
    fun `after a move, the old name does not stay when the phone does not answer`() = test {
        find()
        assertEquals("Paris", here().name)
        name = null
        position = Position(GridPoint.of(43.2951, 5.3743), uncertaintyKm = 0.1)
        find()
        assertEquals("Near Marseille", here().name)
    }

    @Test
    fun `without the forecast for the new place, the old place keeps its name`() = test {
        find()
        answers["/v1/forecast"] = MockResponse(code = 500)
        name = null
        position = Position(GridPoint.of(43.2951, 5.3743), uncertaintyKm = 0.1)
        find()
        assertEquals("Paris", here().name)
    }

    /** The answer is about where the phone was. Until 0.1.1 it was written to where the phone is now, and stayed there. */
    @Test
    fun `when the phone moves while its name is looked for, the new place does not get the old name`() = test {
        val old = PlaceName("Old Village", "Île-de-France", "France", "FR")
        name = old
        find()
        language = Locale.CHINESE
        naming = {
            naming = {}
            position = Position(GridPoint.of(45.7640, 4.8357), uncertaintyKm = 0.1)
            name = PlaceName("New Village", "Rhône", "France", "FR")
            find()
            name = old
        }
        places.translateNames()
        assertEquals("New Village" to GridPoint.of(45.7640, 4.8357), here().run { name to point })
        assertEquals("Rhône", here().region)
        // Also not later.
        name = PlaceName("New Village", "Rhône", "France", "FR")
        places.translateNames()
        find()
        assertEquals("New Village", here().name)
    }
}
