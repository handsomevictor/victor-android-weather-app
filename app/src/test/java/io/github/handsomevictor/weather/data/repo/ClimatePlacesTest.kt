package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.HistoryStopRow
import io.github.handsomevictor.weather.data.local.HistoryYearRow
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.local.toRow
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.domain.climate.DayClimate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class ClimatePlacesTest : ClimateTestBase() {
    private val chosen by lazy { ClimatePlaces(database.climate(), places.all, finder, clock, places::translateNames, places::nameOf) }
    private val paris = place("Paris")
    private val rio = place("Rio de Janeiro", GridPoint.of(-22.9519, -43.2105), "America/Sao_Paulo")
    private val reykjavik = place("Reykjavik", GridPoint.of(64.1355, -21.8954), "Atlantic/Reykjavik")
    private val longyearbyen = place("Longyearbyen", GridPoint.of(78.22, 15.65), "Arctic/Longyearbyen")

    private suspend fun shown() = chosen.shown.first().map { it.place.name to it.slot }

    private suspend fun save(name: String, point: GridPoint, isCurrent: Boolean = false) = database.places().put(
        PlaceRow(0, isCurrent, name, null, null, null, "Europe/Paris", point.id, 0, 0),
    )

    @Test
    fun `starts with the first saved place, and follows it until the user chooses one`() = test {
        assertEquals(emptyList<Any>(), shown())
        save("Paris", eiffelTower, isCurrent = true)
        assertEquals(listOf("Paris" to 0), shown())
        chosen.look(chosen.shown.first().single().place)
        database.places().put(database.places().currentLocation()!!.copy(name = "Rio de Janeiro", gridId = rio.point.id))
        assertEquals("looking is not choosing", listOf("Rio de Janeiro" to 0), shown())
        chosen.open(reykjavik)
        assertEquals(listOf("Reykjavik" to 0), shown())
    }

    @Test
    fun `the current location uses the history nearby when it has moved a little`() = test {
        fun moved(kilometers: Double) = GridPoint.of(eiffelTower.latitude + kilometers / 111, eiffelTower.longitude)
        suspend fun moveTo(point: GridPoint) = database.places().put(database.places().currentLocation()!!.copy(gridId = point.id))
        suspend fun point() = chosen.shown.first().single().place.point
        save("Paris", eiffelTower, isCurrent = true)
        chosen.look(chosen.shown.first().single().place)
        moveTo(moved(kilometers = 7.0))
        assertEquals("the same climate", eiffelTower, point())
        assertEquals(eiffelTower, chosen.saved.first().single().point)
        chosen.open(places.all.first().single())
        assertEquals(eiffelTower, point())
        moveTo(moved(kilometers = 12.0))
        assertEquals("too far away", moved(kilometers = 12.0), chosen.saved.first().single().point)
        // Another saved place nearby is a place of its own, and so is everything that the user has chosen by its name.
        val close = place("Close by", moved(kilometers = 13.0))
        save("Close by", close.point)
        chosen.look(close)
        assertEquals(listOf(moved(kilometers = 12.0), close.point), chosen.saved.first().map { it.point })
        chosen.open(place("Paris", moved(kilometers = 3.0)))
        assertEquals(moved(kilometers = 3.0), point())
    }

    @Test
    fun `a place keeps its colour when others come and go`() = test {
        save("Paris", eiffelTower)
        chosen.add(rio)
        chosen.add(reykjavik)
        assertEquals(listOf("Paris" to 0, "Rio de Janeiro" to 1, "Reykjavik" to 2), shown())
        chosen.add(longyearbyen)
        assertEquals("three is the most", 3, shown().size)
        chosen.remove(rio.point)
        assertEquals(listOf("Paris" to 0, "Reykjavik" to 2), shown())
        chosen.add(longyearbyen)
        assertEquals(listOf("Paris" to 0, "Reykjavik" to 2, "Longyearbyen" to 1), shown())
        chosen.replace(paris.point, rio)
        assertEquals(listOf("Rio de Janeiro" to 0, "Reykjavik" to 2, "Longyearbyen" to 1), shown())
        // After a restart as well.
        assertEquals(shown(), ClimatePlaces(database.climate(), places.all, finder, clock).shown.first().map { it.place.name to it.slot })
    }

    @Test
    fun `a place is never there twice, and the last one stays`() = test {
        chosen.open(paris)
        chosen.add(paris)
        assertEquals(listOf("Paris" to 0), shown())
        chosen.add(rio)
        chosen.replace(paris.point, rio)
        assertEquals(listOf("Rio de Janeiro" to 0), shown())
        chosen.remove(rio.point)
        assertEquals(listOf("Rio de Janeiro" to 0), shown())
    }

    @Test
    fun `looking at a place does not save it, but it stays in the list`() = test {
        for (place in listOf(paris, rio, reykjavik)) {
            clock.time += Duration.ofMinutes(1)
            chosen.open(place)
        }
        assertEquals(listOf("Reykjavik", "Rio de Janeiro", "Paris"), chosen.lookedAt.first().map { it.name })
        assertTrue(places.all.first().isEmpty())
        clock.time += Duration.ofMinutes(1)
        chosen.look(paris)
        assertEquals("Paris", chosen.lookedAt.first().first().name)
        assertEquals(listOf("Reykjavik" to 0), shown())
    }

    @Test
    fun `the name that was found later is used`() = test {
        chosen.open(place(""))
        assertEquals(listOf("" to 0), shown())
        save("Paris", eiffelTower, isCurrent = true)
        assertEquals(listOf("Paris" to 0), shown())
    }

    private suspend fun find(name: String) = finder.known(name, Locale.ENGLISH).first()

    @Test
    fun `a city that the app knows gets its time zone with the first answer`() = test {
        // The invented source says for every place that it is in Paris.
        val found = find("Rio de Janeiro")
        val place = chosen.remember(found)
        chosen.open(place)
        assertEquals("", chosen.shown.first().single().place.timezone)
        climates.load(place)
        withTimeout(10_000) { chosen.shown.first { it.single().place.timezone == "Europe/Paris" } }
        climates.waitFor(place) { it == null }
        // Found again without its time zone.
        assertEquals("Europe/Paris", chosen.remember(found).timezone)
        assertEquals(listOf("Rio de Janeiro" to 0), shown())
    }

    @Test
    fun `the places have their names in the language of the app`() = test {
        val village = FoundPlace(
            "Invented village", "Capital Region", "Iceland", "IS", "Atlantic/Reykjavik", reykjavik.point, geonamesId = 7, language = "en",
        )
        chosen.open(chosen.remember(find("Rio de Janeiro")))
        chosen.add(chosen.remember(village))
        // Without a number, only the phone can say what it is called in another language. This one has no service for that.
        chosen.add(place("Invented town", longyearbyen.point))
        name = null
        fun answer(name: String) = MockResponse(body = """{"id":7,"name":"$name","latitude":64.14,"longitude":-21.9}""")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse(code = 404)
        }
        chosen.translateNames(Locale.CHINESE)
        assertEquals("the others stay", listOf("里约热内卢" to 0, "Invented village" to 1, "Invented town" to 2), shown())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val isAsked = request.url.encodedPath == "/v1/get" && request.url.queryParameter("id") == "7"
                return if (isAsked) answer("村庄") else MockResponse(code = 404)
            }
        }
        clock.time += Duration.ofMinutes(2)
        chosen.translateNames(Locale.CHINESE)
        assertEquals(listOf("里约热内卢" to 0, "村庄" to 1, "Invented town" to 2), shown())
        val requests = server.requestCount
        chosen.translateNames(Locale.CHINESE)
        assertEquals("nothing is left to ask", requests, server.requestCount)
        name = PlaceName("城镇", null, "挪威", "NO")
        chosen.translateNames(Locale.CHINESE)
        assertEquals(listOf("里约热内卢" to 0, "村庄" to 1, "城镇" to 2), shown())
    }

    @Test
    fun `the saved places change their names too, when the weather page is not open`() = test {
        for (name in listOf("Rio de Janeiro", "Reykjavik")) places.add(find(name))
        for (place in places.all.first()) chosen.add(place)
        assertEquals(listOf("Rio de Janeiro" to 0, "Reykjavík" to 1), shown())
        language = Locale.CHINESE
        chosen.translateNames(language)
        assertEquals(listOf("里约热内卢" to 0, "雷克雅未克" to 1), shown())
        assertEquals(listOf("里约热内卢", "雷克雅未克"), chosen.saved.first().map { it.name })
        assertEquals(setOf("里约热内卢", "雷克雅未克"), chosen.lookedAt.first().map { it.name }.toSet())
        language = Locale.ENGLISH
        chosen.translateNames(language)
        assertEquals(listOf("Rio de Janeiro" to 0, "Reykjavík" to 1), shown())
    }

    @Test
    fun `a page that still has the old names does not bring them back`() = test {
        chosen.open(rio)
        chosen.add(reykjavik)
        val before = chosen.shown.first().map { it.place }
        chosen.translateNames(Locale.CHINESE)
        val translated = listOf("里约热内卢" to 0, "雷克雅未克" to 1)
        // What the page does with its places when it opens, and when the user taps on a place of a list.
        for (place in before) chosen.look(place)
        assertEquals(translated, shown())
        for (place in before) chosen.add(place)
        assertEquals(translated, shown())
        chosen.open(before.first())
        assertEquals(translated.take(1), shown())
    }

    @Test
    fun `a village keeps its number when it is no longer a saved place`() = test {
        val village = FoundPlace("Argentière", null, "France", "FR", null, GridPoint.of(45.98, 6.93), geonamesId = 3036985, language = "en")
        places.add(find("Rio de Janeiro"))
        places.add(village)
        val saved = places.all.first().last()
        chosen.open(saved)
        places.remove(saved.id)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse(
                body = """{"id":3036985,"name":"阿让蒂耶尔","country":"法国","country_code":"FR","latitude":45.98,"longitude":6.93}""",
            )
        }
        name = null
        chosen.translateNames(Locale.CHINESE)
        assertEquals(listOf("阿让蒂耶尔" to 0), shown())
    }

    @Test
    fun `a deleted place takes its history with it, unless the user has looked at its climate`() = test {
        for (name in listOf("Rio de Janeiro", "Reykjavik")) places.add(find(name))
        val (first, second) = places.all.first()
        history(first.point)
        history(second.point)
        chosen.look(second)
        for (place in listOf(first, second)) database.climate().putStop(HistoryStopRow(place.point.id))
        places.remove(first.id)
        places.remove(second.id)
        assertFalse(hasHistory(first.point))
        assertTrue(hasHistory(second.point))
        val stops = listOf(first, second).map { database.climate().countStops(it.point.id) }
        assertEquals("cancelled downloads", listOf(0, 1), stops)
        assertEquals(listOf(second.name), chosen.lookedAt.first().map { it.name })
    }

    private suspend fun history(point: GridPoint) {
        database.climate().addToYear(listOf(DayClimate(LocalDate.of(2025, 1, 1)).toRow(point.id)), HistoryYearRow(point.id, 2025, 1))
    }

    private suspend fun hasHistory(point: GridPoint) =
        database.climate().run { years(point.id).isNotEmpty() && days(point.id, 0, 100_000).isNotEmpty() }

    @Test
    fun `the oldest places make room together with their history`() = test {
        save("Paris", eiffelTower)
        history(eiffelTower)
        chosen.look(paris)
        chosen.open(rio)
        history(rio.point)
        // Many others after them, all of them near Reykjavik.
        val others = (1..25).map { place("$it", GridPoint.of(64.1355, -21.8954 + it / 100.0)) }
        for (other in others) {
            clock.time += Duration.ofMinutes(1)
            history(other.point)
            chosen.look(other)
        }
        assertEquals("20 of them and the one on the page", 21, chosen.lookedAt.first().size)
        assertTrue("a saved place", hasHistory(eiffelTower))
        assertTrue("the place on the page", hasHistory(rio.point))
        assertEquals((6..25).toList(), others.filter { hasHistory(it.point) }.map { it.name.toInt() })
    }
}
