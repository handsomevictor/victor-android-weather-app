package io.github.handsomevictor.weather.domain.alerts

import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.File
import java.util.zip.CRC32

/** The real file of the app, and places whose department is known. */
class FrenchZonesTest {
    private fun zonesAt(latitude: Double, longitude: Double, country: String?) = zones.at(GridPoint.of(latitude, longitude), country)

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Paris,                48.86,  2.35, 75",
        "Lyon,                 45.76,  4.84, 69",
        "Toulouse,             43.60,  1.44, 31",
        "Strasbourg,           48.58,  7.75, 67",
        "Lille,                50.63,  3.06, 59",
        "Nantes,               47.22, -1.55, 44",
        "Bordeaux,             44.84, -0.58, 33",
        "Grenoble,             45.19,  5.73, 38",
        "Chamonix,             45.92,  6.87, 74",
        "Corte in Corsica,     42.31,  9.15, 2B",
        "Perpignan (12 km),    42.70,  2.89, 66",
        "Montpellier (10 km),  43.61,  3.88, 34",
    )
    fun `a place inland has the alerts of its department`(name: String, latitude: Double, longitude: Double, department: String) {
        assertEquals(listOf(department), zonesAt(latitude, longitude, "FR"), name)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Dunkerque,            51.03,  2.38, 59, 5910",
        "Le Havre,             49.49,  0.11, 76, 7610",
        "Saint-Malo,           48.65, -2.01, 35, 3510",
        "Brest in its bay,     48.39, -4.49, 29, 2910",
        "Vannes at its gulf,   47.66, -2.76, 56, 5610",
        "La Rochelle,          46.16, -1.15, 17, 1710",
        "Arcachon,             44.66, -1.17, 33, 3310",
        "Biarritz,             43.48, -1.56, 64, 6410",
        "Marseille,            43.30,  5.37, 13, 1310",
        "Nice,                 43.70,  7.27, 06, 0610",
        "Ajaccio,              41.92,  8.74, 2A, 2A10",
        "Bastia,               42.70,  9.45, 2B, 2B10",
    )
    fun `a place at the sea has the coastal zone too`(
        name: String,
        latitude: Double,
        longitude: Double,
        department: String,
        coast: String,
    ) {
        assertEquals(listOf(department, coast), zonesAt(latitude, longitude, "FR"), name)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Cannes,               43.55,  7.01, 06, 0610",
        "Calvi,                42.57,  8.76, 2B, 2B10",
        "Granville,            48.84, -1.60, 50, 5010",
        "Mont-Saint-Michel,    48.64, -1.51, 50, 5010",
        "Île de Sein,          48.04, -4.85, 29, 2910",
        "Chausey,              48.87, -1.83, 50, 5010",
        "Îles Lavezzi,         41.34,  9.25, 2A, 2A10",
    )
    fun `a place just off the simplified coast belongs to the nearest zones`(
        name: String,
        latitude: Double,
        longitude: Double,
        department: String,
        coast: String,
    ) {
        assertEquals(listOf(department, coast), zonesAt(latitude, longitude, "FR"), name)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Boulogne next to Paris,         48.84,  2.24, 92",
        "Vincennes next to Paris,        48.85,  2.44, 94",
        "Les Lilas next to Paris,        48.88,  2.42, 93",
        "Avignon on the Rhône,           43.95,  4.81, 84",
        "Villeneuve on the other side,   43.96,  4.80, 30",
        "Beaucaire on the Rhône,         43.81,  4.64, 30",
        "Tarascon on the other side,     43.81,  4.66, 13",
        "Tournon on the Rhône,           45.07,  4.83, 07",
        "Tain on the other side,         45.07,  4.84, 26",
        "Mâcon on the Saône,             46.31,  4.83, 71",
        "Saint-Laurent on the other side, 46.31, 4.84, 01",
        "Valréas inside of another one,  44.38,  4.99, 84",
        "Saint-Louis next to Basel,      47.59,  7.56, 68",
        "Annemasse next to Geneva,       46.19,  6.24, 74",
        "Forbach next to Saarbrücken,    49.19,  6.90, 57",
    )
    fun `a place next to a border is on the right side`(name: String, latitude: Double, longitude: Double, department: String) {
        assertEquals(listOf(department), zonesAt(latitude, longitude, "FR"), name)
    }

    /** All of them had the alerts of a neighbour when the app rounded the position first, or measured to the coast of the neighbour. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Port-Sainte-Foy,       44.8436,  0.2107, 24,",
        "Nonancourt,            48.7723,  1.1914, 27,",
        "Tarnos,                43.5417, -1.4628, 40, 4010",
        "Sainte-Colombe,        45.5250,  4.8672, 69,",
        "Vallons-de-l'Erdre,    47.5249, -1.1843, 44,",
        "Miniac-Morvan,         48.5143, -1.8998, 35, 3510",
        "Boucau,                43.5277, -1.4656, 64, 6410",
        "Lanmeur,               48.6471, -3.7164, 29, 2910",
        "Les Ormes,             46.9725,  0.6046, 86,",
        "Criquebeuf-sur-Seine,  49.3053,  1.0967, 27,",
        "Hantay,                50.5338,  2.8677, 59,",
        "Redon,                 47.6507, -2.0838, 35,",
        "Bourg-Saint-Andéol,    44.3692,  4.6470, 07,",
        "Saint-Vallier,         45.1785,  4.8146, 26,",
        "Loyettes,              45.7742,  5.2035, 01,",
        "Le Pont-de-Beauvoisin in Savoie, 45.5358, 5.6733, 73,",
        "Le Pont-de-Beauvoisin in Isère,  45.5349, 5.6709, 38,",
        "Sari-Solenzara,        41.8592,  9.3961, 2A, 2A10",
        "Eu,                    50.0493,  1.4171, 76, 7610",
        "Berville-sur-Mer in a department without a coast, 49.4282, 0.3606, 27,",
    )
    fun `a town near a border has its own alerts`(name: String, latitude: Double, longitude: Double, department: String, coast: String?) {
        assertEquals(listOfNotNull(department, coast), zones.at(latitude, longitude, "FR"), name)
    }

    /** Too slow for every day. docs/api-notes.md says where the list comes from. */
    @Test
    @EnabledIfEnvironmentVariable(named = "VAW_TOWN_HALLS", matches = ".+")
    fun `every town hall of France is in its department`() {
        val towns = Json.parseToJsonElement(File(System.getenv("VAW_TOWN_HALLS")).readText()).jsonArray.map { it.jsonObject }
            .filter { it.getValue("code").jsonPrimitive.content < "97" }
        val wrong = towns.mapNotNull { town ->
            val department = town.getValue("codeDepartement").jsonPrimitive.content
            val (longitude, latitude) = town.getValue("mairie").jsonObject.getValue("coordinates").jsonArray.map { it.jsonPrimitive.double }
            val found = zones.at(latitude, longitude, "FR")
            "${town["nom"]} $department $found".takeIf { found != listOf(department) && found != listOf(department, department + "10") }
        }
        assertEquals(emptyList<String>(), wrong)
        assertTrue(towns.size > 34_000)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "Geneva,               46.20,  6.15, CH",
        "Basel,                47.56,  7.59, CH",
        "Kehl near Strasbourg, 48.57,  7.81, DE",
        "Saarbrücken,          49.23,  7.00, DE",
        "Irun near Hendaye,    43.34, -1.79, ES",
        "Monaco,               43.74,  7.42, MC",
        "Saint-Denis de La Réunion, -20.88, 55.45, RE",
        "Pointe-à-Pitre,       16.24, -61.53, GP",
        "The same with the code of France, 16.24, -61.53, FR",
        "Paris in Kentucky,    38.21, -84.25, US",
    )
    fun `other countries and overseas territories have no zones`(name: String, latitude: Double, longitude: Double, country: String) {
        assertEquals(emptyList<String>(), zonesAt(latitude, longitude, country), name)
    }

    @Test
    fun `without the country the position alone has to be enough`() {
        assertEquals(listOf("75"), zonesAt(48.86, 2.35, null))
        assertEquals(listOf("06", "0610"), zonesAt(43.55, 7.01, null)) // Cannes, some metres off the coast in the file
        assertEquals(emptyList<String>(), zonesAt(46.20, 6.15, null)) // Geneva
        assertEquals(listOf("50", "5010"), zonesAt(48.87, -1.83, null)) // Chausey, an island in the file
        assertEquals(emptyList<String>(), zonesAt(49.19, -2.11, null)) // Jersey, 22 km off: it could be anything
    }

    @Test
    fun `names of departments`() {
        assertEquals("Finistère", zones.nameOf("29"))
        assertEquals("Finistère", zones.nameOf("2910"))
        assertEquals("Aube", zones.nameOf("10"))
        assertEquals("Haute-Corse", zones.nameOf("2B10"))
    }

    @Test
    fun `a department is found by its name, however it is written`() {
        assertEquals("05", zones.codeOf("Hautes Alpes"))
        assertEquals("21", zones.codeOf("COTE D'OR"))
        assertEquals("2A", zones.codeOf("Corse-du-Sud"))
        assertEquals("67", zones.codeOf("Bas-Rhin"))
        assertNull(zones.codeOf("Bavaria"))
    }

    /** The app saves the zones of its places. When this test fails, change the edition and the number. */
    @Test
    fun `another file is another edition`() {
        val file = CRC32().apply { update(File(FILE).readBytes()) }.value
        assertEquals(2 to 2_692_734_600L, FrenchZones.EDITION to file)
    }

    private companion object {
        const val FILE = "src/main/assets/alert-zones-france.txt"
        val zones = FrenchZones { File(FILE).readText() }
    }
}
