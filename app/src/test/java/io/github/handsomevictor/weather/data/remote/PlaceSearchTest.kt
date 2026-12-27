package io.github.handsomevictor.weather.data.remote

import io.github.handsomevictor.weather.data.remote.openmeteo.parsePlace
import io.github.handsomevictor.weather.data.remote.openmeteo.parsePlaces
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaceSearchTest {
    private fun places(text: String) = parsePlaces(testJson, text, "en")

    @Test
    fun `reads real answers in both languages`() {
        val chinese = parsePlaces(testJson, fixture("openmeteo/search_zh.json"), "zh").first()
        assertEquals(listOf("巴黎", "法兰西岛", "法国", "FR", "Europe/Paris"), chinese.run { listOf(name, region, country, countryCode, timezone) })
        assertEquals("48.85,2.35", chinese.point.id)
        assertEquals(2988507L to "zh", chinese.geonamesId to chinese.language)
        assertEquals("Reykjavik", places(fixture("openmeteo/search_en.json")).first().name)
    }

    @Test
    fun `nothing found and broken entries give no places`() {
        assertTrue(places("""{"generationtime_ms":0.1}""").isEmpty())
        assertTrue(places("""{"results":[{"id":1,"name":"Nowhere"}]}""").isEmpty())
        assertNull(parsePlace(testJson, "{}", "en"))
    }

    @Test
    fun `an impossible entry does not take the others with it`() {
        val text = """{"results":[{"name":"A","latitude":999,"longitude":2},{"name":"B","latitude":48.86,"longitude":-181},
            {"name":"C","latitude":48.86,"longitude":2.35}]}"""
        assertEquals(listOf("C"), places(text).map { it.name })
    }

    @Test
    fun `a region with the name of its city says nothing`() {
        val place = parsePlace(testJson, """{"id":1,"name":"Reykjavik","admin1":"Reykjavik","latitude":64.14,"longitude":-21.9}""", "en")!!
        assertNull(place.region)
        assertEquals("Reykjavik, null, null, 64.14,-21.90", place.key)
    }
}
