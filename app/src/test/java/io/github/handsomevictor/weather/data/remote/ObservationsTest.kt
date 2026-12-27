package io.github.handsomevictor.weather.data.remote

import io.github.handsomevictor.weather.data.remote.meteofrance.observationUrl
import io.github.handsomevictor.weather.data.remote.meteofrance.parseObservation
import io.github.handsomevictor.weather.data.remote.meteofrance.parseStations
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class ObservationsTest {
    private val stations = parseStations(fixture("meteofrance/stations.csv"))
    private val station = stations.first { it.name == "PARIS-MONTSOURIS" }
    private fun parse(text: String) = parseObservation(testJson, text, station, 5.0)

    @Test
    fun `reads the station list and skips broken lines`() {
        assertEquals(6, stations.size)
        assertEquals("01014002", stations.first().id)
        assertEquals("01014002", parseStations("id_station;nom_usuel;latitude;longitude\n1014002;A;46;5").single().id)
        assertTrue(parseStations("").isEmpty())
        assertTrue(parseStations("<html>error</html>").isEmpty())
    }

    /** The only real answer that is public. It is from 2024 and version 1, see docs/api-notes.md. */
    @Test
    fun `reads a real answer`() {
        val observation = parse(fixture("meteofrance/observation_v1_real.json"))!!
        assertEquals(Instant.parse("2024-05-06T13:36:00Z"), observation.time)
        assertEquals(10.6, observation.temperature!!, 1e-6)
        assertEquals(90, observation.humidity)
        assertEquals(210, observation.windDirection)
        assertEquals(7.2, observation.windSpeed!!, 1e-6)
        assertEquals(14.04, observation.windGusts!!, 1e-6)
        assertEquals(0.0, observation.precipitation)
        assertNull(observation.pressure)
    }

    @Test
    fun `converts the units of an observation`() {
        val observation = parse(fixture("meteofrance/observation_v2_from_documentation.json"))!!
        assertEquals(Instant.parse("2026-12-23T12:00:00Z"), observation.time)
        assertEquals(7.2, observation.temperature!!, 1e-6)
        assertEquals(12.6, observation.windSpeed!!, 1e-6)
        assertEquals(25.2, observation.windGusts!!, 1e-6)
        assertEquals(1018.4, observation.pressure!!, 1e-6)
        assertEquals(0.2, observation.precipitation)
    }

    @Test
    fun `also reads a FeatureCollection and a plain list`() {
        val list = fixture("meteofrance/observation_v2_from_documentation.json")
        assertEquals(parse(list), parse("""{"type":"FeatureCollection","features":$list}"""))
        assertEquals(6.85, parse("""[{"validity_time":"2026-12-23T12:00:00Z","t":280}]""")!!.temperature!!, 1e-6)
    }

    @Test
    fun `an unknown station and impossible values`() {
        assertNull(parse("[]"))
        assertNull(parse("""[{"t":280}]"""))
        assertNull(parse("""[{"validity_time":"2026-12-23T12:00:00Z","t":0}]""")!!.temperature)
    }

    @Test
    fun `asks for version 2 of the API`() = assertEquals(
        "/public/DPObs/v2/station/infrahoraire-6m",
        observationUrl("https://public-api.meteofrance.fr/public/".toHttpUrl(), station.id).encodedPath,
    )
}
