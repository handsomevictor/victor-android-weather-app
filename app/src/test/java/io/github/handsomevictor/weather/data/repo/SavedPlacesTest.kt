package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.location.Position
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** The places of the user: added, moved and deleted, with their weather and their names. */
@RunWith(RobolectricTestRunner::class)
class SavedPlacesTest : RepositoryTestBase() {
    private suspend fun all(): List<Place> = places.all.first()
    private suspend fun names() = all().map { it.name }
    private suspend fun find(name: String, locale: Locale = Locale.ENGLISH) = finder.known(name, locale).first()
    private suspend fun add(name: String): Long = (places.add(find(name)) as AddResult.Added).id

    @Test
    fun `places come at the end, only once, and 20 at most`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        val tokyo = add("Tokyo")
        add("New York")
        assertEquals(listOf("Paris", "Tokyo", "New York"), names())
        assertEquals(AddResult.AlreadyThere(tokyo), places.add(find("东京", Locale.CHINESE)))

        val more = listOf(
            "London", "Berlin", "Rome", "Madrid", "Lisbon", "Oslo", "Stockholm", "Helsinki", "Athens", "Cairo", "Delhi", "Beijing", "Seoul", "Lima", "Quito",
            "Havana", "Nairobi", "Dakar",
        )
        more.forEach { add(it) }
        assertEquals(1 + PlaceRepository.MOST_PLACES, all().size)
        assertEquals(AddResult.TooMany, places.add(find("Kyoto")))
        assertEquals("Dakar", names().last())
    }

    @Test
    fun `a deleted place takes its weather with it, also when it is still on the way`() = test {
        val id = add("Tokyo")
        val tokyo = all().single()
        weather.refresh(tokyo, ForecastDetail.Full)
        assertEquals(1, database.savedPlaces().forecasts(tokyo.point.id).size)

        val removed = places.remove(id)!!
        assertTrue(all().isEmpty())
        assertTrue(database.savedPlaces().forecasts(tokyo.point.id).isEmpty())
        assertNull(places.remove(id))

        // Its refresh was already running.
        weather.refresh(tokyo, ForecastDetail.Full)
        assertTrue(database.savedPlaces().forecasts(tokyo.point.id).isEmpty())

        places.restore(removed)
        assertEquals(listOf(tokyo.copy(timezone = all().single().timezone)), all())
        assertEquals("with its weather, so also without a connection", 1, database.savedPlaces().forecasts(tokyo.point.id).size)
    }

    @Test
    fun `the weather stays when the phone is at the same place`() = test {
        position = Position(find("Tokyo").point, uncertaintyKm = 0.1)
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        places.remove(add("Tokyo"))
        assertNotNull(weather.weather(find("Tokyo").point).first())
    }

    @Test
    fun `the place where the phone is stays`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        val here = all().single()
        assertNull(places.remove(here.id))
        places.move(here.id, 1)
        assertEquals(listOf(here), all())
        assertNotNull(weather.weather(here.point).first())
    }

    /** A town at the Rhône. The middle of its grid point lies in the department on the other side. */
    private val tain =
        FoundPlace("Tain-l'Hermitage", null, "France", "FR", null, GridPoint.of(45.0705, 4.8345), exact = GeoPoint(45.0705, 4.8345))

    private suspend fun zones() = database.savedPlaces().all().associate { it.name to it.exactZones }

    @Test
    fun `the alert zones are those of the exact position, and only their codes are saved`() = test {
        val answer = """{"id": 1, "name": "Tain-l'Hermitage", "country_code": "FR", "latitude": 45.0705, "longitude": 4.8345}"""
        answers["/v1/search"] = MockResponse(body = """{"results": [$answer]}""")
        assertEquals(tain.exact, places.search("Tain-l'Hermitage", Locale.ENGLISH).single().exact)
        places.add(places.search("Tain-l'Hermitage", Locale.ENGLISH).single())
        listOf("Paris", "Nice", "Tokyo").forEach { add(it) }
        assertEquals(mapOf("Tain-l'Hermitage" to "26", "Paris" to "75", "Nice" to "06 0610", "Tokyo" to ""), zones())
        assertEquals("45.07,4.83", database.savedPlaces().all().first().gridId)
    }

    @Test
    fun `two places at one grid point are both saved when they are in two departments`() = test {
        val tournon = tain.copy(name = "Tournon", exact = GeoPoint(45.0680, 4.8310))
        val id = (places.add(tain) as AddResult.Added).id
        assertTrue(places.add(tournon) is AddResult.Added)
        assertEquals(AddResult.AlreadyThere(id), places.add(tain.copy(name = "Another one there")))
        assertEquals("as before", AddResult.AlreadyThere(id), places.add(tain.copy(name = "Without an exact position", exact = null)))
        assertEquals(mapOf("Tain-l'Hermitage" to "26", "Tournon" to "07"), zones())

        val removed = places.remove(id)!!
        assertEquals(mapOf("Tournon" to "07"), zones())
        places.restore(removed)
        places.restore(removed)
        assertEquals(mapOf("Tain-l'Hermitage" to "26", "Tournon" to "07"), zones())
    }

    @Test
    fun `places are moved, deleted and brought back in their order`() = test {
        val ids = listOf("Tokyo", "New York", "London", "Cairo").map { add(it) }
        places.move(ids[3], 0)
        assertEquals(listOf("Cairo", "Tokyo", "New York", "London"), names())
        places.move(ids[3], 2)
        assertEquals(listOf("Tokyo", "New York", "Cairo", "London"), names())
        places.move(ids[0], 99)
        assertEquals(listOf("New York", "Cairo", "London", "Tokyo"), names())
        places.move(12345, 0)

        val removed = places.remove(ids[3])!!
        assertEquals(listOf("New York", "London", "Tokyo"), names())
        places.restore(removed)
        assertEquals(listOf("New York", "Cairo", "London", "Tokyo"), names())
        places.restore(removed)
        assertEquals("only once", 4, all().size)
    }

    @Test
    fun `the names follow the language of the app`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        add("Tokyo")
        val village = FoundPlace("Argentière", null, "France", "FR", null, GridPoint.of(45.98, 6.93), geonamesId = 3036985, language = "en")
        places.add(village)
        assertEquals(listOf("Paris", "Tokyo", "Argentière"), names())

        language = Locale.CHINESE
        special = { MockResponse(code = 404) }
        places.translateNames()
        assertEquals("the app knows two of them itself", listOf("巴黎", "东京", "Argentière"), names())
        special = { null }
        answers["/v1/get"] = MockResponse(body = """{"id":3036985,"name":"阿让蒂耶尔","country":"法国","country_code":"FR","latitude":45.98,"longitude":6.93}""")
        places.translateNames()
        assertEquals(listOf("巴黎", "东京", "阿让蒂耶尔"), names())
        assertEquals(listOf("法国", "日本", "法国"), all().map { it.country })

        val requests = server.requestCount
        places.translateNames()
        assertEquals("nothing is left to do", requests, server.requestCount)
        language = Locale.ENGLISH
        places.translateNames()
        assertEquals("Tokyo", names()[1])
    }

    @Test
    fun `a place from the globe gets its name from the phone`() = test {
        fun onTheGlobe(name: String, point: GridPoint) = FoundPlace(name, null, "Norway", "NO", null, point, geonamesId = null, language = "")
        places.add(onTheGlobe("Ny-Ålesund", GridPoint.of(78.92, 11.93)))
        places.add(onTheGlobe("Longyearbyen", GridPoint.of(78.22, 15.65)))
        val village = FoundPlace("Argentière", null, "France", "FR", null, GridPoint.of(45.98, 6.93), geonamesId = 3036985, language = "en")
        places.add(village)
        answers["/v1/get"] = MockResponse(code = 404)

        language = Locale.CHINESE
        name = null
        places.translateNames()
        assertEquals("a name that nobody knows stays", "Ny-Ålesund", names()[0])
        name = PlaceName("新奥勒松", "斯瓦尔巴", "挪威", "NO")
        places.translateNames()
        assertEquals("新奥勒松" to "挪威", all()[0].run { this.name to country })
        assertEquals("朗伊尔城", names()[1])
        assertEquals("a place with a number is not one of the phone", "Argentière", names()[2])
    }

    @Test
    fun `the phone is found in the language of the app`() = test {
        language = Locale.CHINESE
        // As the service of Google answers in Chinese.
        name = PlaceName("Paris", "Île-de-France", "法国", "FR")
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        assertEquals("巴黎" to "法国", all().single().run { this.name to country })
    }

    @Test
    fun `a place that was saved by an older version gets its name`() = test {
        database.places().put(PlaceRow(0, false, "Tokyo", null, "Japan", "JP", "Asia/Tokyo", "35.69,139.69", 0, updatedAt = 0))
        language = Locale.CHINESE
        places.translateNames()
        assertEquals(listOf("东京"), names())
    }
}
