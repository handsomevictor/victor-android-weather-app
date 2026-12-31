package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** With the real list of the app. */
class TownsTest {
    private val towns = Towns { File("src/main/assets/towns.tsv").inputStream() }
    private fun at(latitude: Double, longitude: Double) = runBlocking { towns.nearest(GridPoint.of(latitude, longitude)) }

    @Test
    fun `at places that everybody knows, it is the town that people would say`() {
        val places = mapOf(
            "Eiffel Tower" to at(48.8584, 2.2945) to "Paris", "Palace of Versailles" to at(48.8049, 2.1204) to "Versailles",
            "Fontainebleau" to at(48.4020, 2.7016) to "Fontainebleau", "Mont Blanc" to at(45.9237, 6.8694) to "Chamonix-Mont-Blanc",
            "Pont Valentré" to at(44.4450, 1.4316) to "Cahors", "the cliffs" to at(49.707, 0.205) to "Étretat",
            "Statue of Liberty" to at(40.6892, -74.0445) to "New York", "Golden Gate Bridge" to at(37.8199, -122.4783) to "San Francisco",
            "Forbidden City" to at(39.9163, 116.3972) to "Beijing", "The Bund" to at(31.2400, 121.4900) to "Shanghai",
            "West Lake" to at(30.2431, 120.1500) to "Hangzhou", "Shibuya Crossing" to at(35.6595, 139.7005) to "Tokyo",
            "Colosseum" to at(41.8902, 12.4922) to "Rome", "Matterhorn" to at(46.0207, 7.7491) to "Zermatt", "Uluru" to at(-25.3444, 131.0369) to "Yulara",
            // Beside a larger city, or between its districts.
            "the middle of Brazzaville" to at(-4.2661, 15.2832) to "Brazzaville", "the middle of Foshan" to at(23.0268, 113.1315) to "Foshan",
            "the middle of Manila" to at(14.6042, 120.9822) to "Manila", "the middle of Giza" to at(30.0081, 31.2109) to "Giza", "Sacré-Cœur" to at(48.8867, 2.3431) to "Paris",
            "Brooklyn Bridge" to at(40.7061, -73.9969) to "New York", "Taipei 101" to at(25.0340, 121.5645) to "Taipei",
            // Beside a border.
            "Hong Kong airport" to at(22.3080, 113.9185) to "Hong Kong", "the middle of Shenzhen" to at(22.5431, 114.0579) to "Shenzhen",
            "Yantian, a district of Shenzhen" to at(22.5570, 114.2370) to "Shenzhen",
            "Ruins of St. Paul's" to at(22.1976, 113.5408) to "Macau", "Monte Carlo Casino" to at(43.7392, 7.4283) to "Monaco",
            "Old City of Jerusalem" to at(31.7780, 35.2354) to "Jerusalem", "Strasbourg Cathedral" to at(48.5818, 7.7509) to "Strasbourg",
            "the middle of Kehl" to at(48.5717, 7.8153) to "Kehl", "Merlion" to at(1.2868, 103.8545) to "Singapore",
        )
        assertEquals(places.mapKeys { it.key.first }, places.entries.associate { (key, _) -> key.first to key.second?.name })
        assertEquals("巴黎", at(48.8584, 2.2945)?.chinese)
    }

    @Test
    fun `far from every town there is none, also at the ends of the map`() {
        assertEquals(null, at(-48.88, -123.39), "the loneliest place of the ocean")
        for (latitude in listOf(90.0, -90.0)) for (longitude in listOf(0.0, 180.0, -180.0)) assertEquals(null, at(latitude, longitude))
        // On both sides of the line where the day begins.
        assertEquals("Egvekinot", at(66.32, 179.99)?.name)
        assertEquals("Egvekinot", at(66.32, -179.99)?.name)
    }

    /** The index must not hide anybody: every 500th town is found at its own position, or a larger city around it. */
    @Test
    fun `towns are found where they are`() {
        val lines = File("src/main/assets/towns.tsv").readLines().drop(1).map { it.split('\t') }.filter { it.size > 5 }.filterIndexed { index, _ -> index % 500 == 0 }
        val missing = lines.filter { at(it[0].toDouble(), it[1].toDouble()) == null }
        assertTrue(missing.isEmpty()) { "$missing" }
        assertTrue(lines.count { at(it[0].toDouble(), it[1].toDouble())?.name == it[5] } > lines.size * 0.95)
    }

    @Test
    fun `every line can be read, from south to north, and the best known cities are there`() {
        val (index, lines) = File("src/main/assets/towns.tsv").readLines().map { it.split('\t') }.let { it.first() to it.drop(1) }
        assertEquals(181, index.size)
        assertTrue(lines.size > 130_000)
        assertTrue(lines.all { it.size in 5..7 && it[4].length == 2 && it.getOrNull(5) != "" && it[0].toDouble() in -90.0..90.0 && it[1].toDouble() in -180.0..180.0 })
        assertTrue(lines.all { it[2].isEmpty() || it[2].toInt() > 10 })
        assertEquals(lines.map { it[0].toDouble() }.sorted(), lines.map { it[0].toDouble() })
        val cities = File("src/main/assets/cities.tsv").readLines().take(300).map { it.split('\t') }
        val missing = cities.map { it[1] } - lines.mapNotNull { it.getOrNull(5) }.toSet()
        assertTrue(missing.isEmpty()) { "$missing" }
    }
}
