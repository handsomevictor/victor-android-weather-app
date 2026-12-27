package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.di.simplified
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.nextRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Duration
import java.util.Locale

/** The search with the real list of cities and saved answers of Open-Meteo. */
@RunWith(RobolectricTestRunner::class)
class PlaceFinderTest : RepositoryTestBase() {
    private fun List<FoundPlace>.texts() = map { listOfNotNull(it.name, it.region, it.country).joinToString() }

    @Test
    fun `a city is found in the language of the app, whatever language was typed`() = test {
        assertEquals("巴黎, 法国", finder.search("巴黎", Locale.CHINESE).texts().first())
        assertEquals("Paris, France", finder.search("巴黎", Locale.ENGLISH).texts().first())
        assertEquals("巴黎, 法国", finder.search("Paris", Locale.CHINESE).texts().first())
        // Chinese names are only found when the answer is to be in Chinese, too. The second search needs no request.
        assertEquals(listOf("巴黎" to "zh", "paris" to "zh"), List(server.requestCount) { server.nextRequest().url.run { queryParameter("name") to queryParameter("language") } })
    }

    @Test
    fun `what the app knows comes first, and nothing is there twice`() = test {
        val found = finder.search("巴黎", Locale.CHINESE)
        assertEquals(listOf("巴黎, 法国", "巴黎, 肯塔基州, 美国", "巴黎, 阿肯色州, 美国"), found.texts())
        assertEquals("48.85,2.35", found.first().point.id)
    }

    @Test
    fun `names in traditional letters are shown in simplified ones, and are understood`() = test {
        answers["/v1/search"] = MockResponse(
            body = """{"results":[{"id":1,"name":"成田國際機場","admin1":"千葉縣","country":"日本","country_code":"JP","latitude":35.77,"longitude":140.39}]}""",
        )
        assertEquals(listOf("成田国际机场, 千叶县, 日本"), finder.search("成田國際機場", Locale.CHINESE).texts())
        assertEquals("纽约, 纽约州, 美国", finder.known("紐約", Locale.CHINESE).texts().first())
        // It is asked in both ways, because Open-Meteo has only one of them. Other texts are asked once.
        val asked = List(server.requestCount) { server.nextRequest().url.queryParameter("name") }
        assertEquals(listOf("成田國際機場", "成田国际机场"), asked)
        finder.search("紐約", Locale.CHINESE)
        finder.search("大阪狭山", Locale.CHINESE)
        assertEquals(listOf("紐約", "纽约", "大阪狭山"), List(3) { server.nextRequest().url.queryParameter("name") })
    }

    @Test
    fun `letters that belong to simplified names stay`() {
        val names = listOf("大阪市", "氹仔", "乾县", "於潜", "松阪")
        assertEquals(names, names.map(::simplified))
        assertEquals("后龙, 干支, 台北", simplified("後龍, 幹支, 臺北"))
    }

    @Test
    fun `every city of the list is found by each of its names`() = test {
        val cities = File("src/main/assets/cities.tsv").readLines().map { it.split('\t') }
        suspend fun missing(city: List<String>): List<String> {
            val point = GridPoint.of(city[7].toDouble(), city[8].toDouble())
            return (city[2].split('|') + city[1] + city[3]).filter { name -> name.isNotEmpty() && finder.known(name, Locale.CHINESE).none { it.point == point } }
        }
        // Side by side, because these are 15,000 searches.
        val missing = coroutineScope { cities.chunked(200).map { part -> async(Dispatchers.Default) { part.flatMap { missing(it) } } }.awaitAll() }
        assertEquals(emptyList<String>(), missing.flatten())
    }

    /** Open-Meteo says "Munich" for the city, but two villages are really called "München" in its list. */
    @Test
    fun `a large city is found by its own name before a village that is called the same`() = test {
        fun row(id: Long, name: String, region: String, latitude: Double, longitude: Double) =
            """{"id":$id,"name":"$name","admin1":"$region","country":"Germany","country_code":"DE","latitude":$latitude,"longitude":$longitude}"""
        val found = listOf(
            row(2867714, "Munich", "Bavaria", 48.14, 11.58), row(2867711, "München", "Brandenburg", 51.63, 13.31), row(2867712, "München", "Bavaria", 48.6, 13.4),
        )
        answers["/v1/search"] = MockResponse(body = """{"results":[${found.joinToString()}]}""")
        val texts = finder.search("München", Locale.ENGLISH).texts()
        assertEquals(listOf("Munich, Germany", "München, Brandenburg, Germany", "München, Bavaria, Germany"), texts)
        assertEquals("慕尼黑, 德国", finder.search("münchen", Locale.CHINESE).texts().first())
        assertEquals("while the user is typing", "Munich, Germany", finder.known("Münch", Locale.ENGLISH).texts().first())
    }

    @Test
    fun `without a connection the known cities are there`() = test {
        special = { MockResponse(code = 404) }
        assertThrows(IOException::class.java) { test { finder.search("Tokyo", Locale.ENGLISH) } }
        assertEquals("Tokyo, Japan", finder.known("Tokyo", Locale.ENGLISH).texts().first())
        assertEquals("东京, 日本", finder.known("东", Locale.CHINESE).texts().first())
        assertTrue("one letter says nothing", finder.known("T", Locale.ENGLISH).isEmpty())
    }

    @Test
    fun `an answer stays while the user goes on typing, as long as it fits`() = test {
        val airport = finder.search("Reykjavik", Locale.ENGLISH).also { assertEquals(2, it.size) }.last()
        assertEquals("Reykjavik Airport", airport.name)
        assertEquals(listOf(airport), finder.known("Reykjavik A", Locale.ENGLISH, before = listOf(airport)))
        assertTrue(finder.known("Reykjavik B", Locale.ENGLISH, before = listOf(airport)).isEmpty())
    }

    @Test
    fun `a search is saved for 30 days, per language of the answer`() = test {
        finder.search(" Reykjavik ", Locale.ENGLISH)
        finder.search("reykjavik", Locale.ENGLISH)
        assertEquals(1, server.requestCount)
        finder.search("reykjavik", Locale.CHINESE)
        assertEquals(2, server.requestCount)
        clock.time += Duration.ofDays(31)
        finder.search("reykjavik", Locale.ENGLISH)
        assertEquals(3, server.requestCount)
        assertTrue(finder.search("x", Locale.ENGLISH).isEmpty())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `the name in the other language comes from the list, or from Open-Meteo`() = test {
        assertEquals("巴黎", finder.translated("Paris", null, eiffelTower, Locale.CHINESE, ask = false)?.name)
        assertEquals("Paris", finder.translated("巴黎", null, eiffelTower, Locale.ENGLISH, ask = false)?.name)
        // A village near Chamonix.
        val village = GridPoint.of(45.98, 6.93)
        assertNull(finder.translated("Argentière", 3036985, village, Locale.CHINESE, ask = false))
        assertEquals(0, server.requestCount)
        answers["/v1/get"] = MockResponse(body = """{"id":3036985,"name":"阿让蒂耶尔","country":"法国","country_code":"FR","latitude":45.98,"longitude":6.93}""")
        assertEquals("阿让蒂耶尔", finder.translated("Argentière", 3036985, village, Locale.CHINESE, ask = true)?.name)
        assertEquals("zh", server.nextRequest().url.queryParameter("language"))
        assertNull("nobody can be asked without its number", finder.translated("Argentière", null, village, Locale.CHINESE, ask = true))
    }

    private fun answer(name: String) = MockResponse(body = fixture("openmeteo/$name.json"))

    init {
        special = { request ->
            when (request.url.queryParameter("name")) {
                "reykjavik" -> answer("search_en")
                "巴黎", "paris" -> answer("search_zh")
                else -> null
            }
        }
    }
}
