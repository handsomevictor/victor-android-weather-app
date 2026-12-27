package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** With the real list of the app. */
class CitiesTest {
    private fun exact(text: String) = runBlocking { cities.search(listOf(text), most = 8) }.exact
    private fun similar(text: String) = runBlocking { cities.search(listOf(text), most = 8) }.similar

    @Test
    fun `a city is found by its name in both languages, however it is written`() {
        val names = mapOf(
            "东京" to "Tokyo", "纽约" to "New York", "首尔" to "Seoul", "北京" to "Beijing", "北京市" to "Beijing",
            "tokyo" to "Tokyo", " New  york " to "New York", "munich" to "Munich", "sao paulo" to "São Paulo", "SÃO PAULO" to "São Paulo",
            "reykjavik" to "Reykjavík", "lodz" to "Łódź", "urumqi" to "Ürümqi",
            // The name in the country.
            "St Petersburg" to "Saint Petersburg",
        )
        assertEquals(names, names.mapValues { exact(it.key).firstOrNull()?.english })
    }

    @Test
    fun `the beginning is enough, the largest city comes first`() {
        assertEquals("Paris", similar("pari").first().english)
        assertEquals("里约热内卢", similar("里约").first().chinese)
        assertEquals("Rio de Janeiro", similar("janeiro").first().english, "a later word")
        assertEquals(8, similar("s").size)
        assertTrue(exact("s").isEmpty())
    }

    @Test
    fun `cities with the same name say where they are`() {
        val portland = exact("Portland")
        assertEquals(listOf("Oregon", "Maine", "Victoria"), portland.map { it.region })
        assertEquals(listOf("俄勒冈州", "缅因州", "维多利亚州"), portland.map { it.chineseRegion })
        val cities = exact("London").map { it.countryCode to it.region }
        assertEquals(listOf("GB" to null, "CA" to "Ontario", "US" to "Kentucky"), cities)
    }

    @Test
    fun `of two cities with the same name, the larger and better known one comes first`() {
        val first = mapOf(
            "奥克兰" to "Auckland", "维多利亚" to "Victoria", "圣路易斯" to "St. Louis", "纽卡斯尔" to "Newcastle upon Tyne", "圣地亚哥" to "Santiago",
        )
        assertEquals(first, first.mapValues { exact(it.key).first().english })
        assertEquals(listOf("CA", "NZ", "GB", "ES"), listOf("Victoria", "Auckland", "York", "Valencia").map { exact(it).first().countryCode })
    }

    @Test
    fun `a city is found by the name that the people there use`() {
        val names = mapOf(
            "München" to "Munich", "Wien" to "Vienna", "Köln" to "Cologne", "Genève" to "Geneva", "Bruxelles" to "Brussels", "Lisboa" to "Lisbon",
            "Praha" to "Prague", "Warszawa" to "Warsaw", "København" to "Copenhagen", "Milano" to "Milan", "Roma" to "Rome", "Москва" to "Moscow",
            "Αθήνα" to "Athens", "東京" to "Tokyo", "京都" to "Kyoto", "서울" to "Seoul", "القاهرة" to "Cairo", "Genf" to "Geneva", "Brussel" to "Brussels",
            "Firenze" to "Florence", "Санкт-Петербург" to "Saint Petersburg",
        )
        assertEquals(names, names.mapValues { exact(it.key).firstOrNull()?.english })
    }

    @Test
    fun `a city keeps its name when only a few people call a larger one so`() {
        val countries = mapOf("San Luis" to "AR", "Siracusa" to "IT", "Florencia" to "CO", "Faro" to "PT", "津市" to "CN", "Filadelfia" to "PY")
        assertEquals(countries, countries.mapValues { exact(it.key).firstOrNull()?.countryCode })
    }

    @Test
    fun `what is no name finds nothing`() {
        for (text in listOf("", "   ", "-", "·", "xqzw", "巴黎铁塔")) {
            assertEquals(Cities.Found(), runBlocking { cities.search(listOf(text), most = 8) }, "'$text'")
        }
    }

    @Test
    fun `a name belongs to the city that is near`() = runBlocking {
        val eiffelTower = GridPoint.of(48.8584, 2.2945)
        assertEquals("巴黎", cities.named("Paris", eiffelTower)?.chinese)
        assertEquals("巴黎", cities.named("巴黎", eiffelTower)?.chinese)
        assertNull(cities.named("Paris", GridPoint.of(38.2098, -84.2530)), "Paris in Kentucky is not in the list, and is not the capital")
        assertNull(cities.named("Neuilly-sur-Seine", eiffelTower))
        assertNull(cities.named("", eiffelTower))
        assertEquals("雷克雅未克", cities.numbered(3413829)?.chinese)
        assertNull(cities.numbered(1))
    }

    private companion object {
        /** Read once, as in the app. */
        val cities = Cities { File("src/main/assets/cities.tsv").inputStream() }
    }
}
