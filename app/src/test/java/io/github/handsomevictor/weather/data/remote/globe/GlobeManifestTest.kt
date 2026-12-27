package io.github.handsomevictor.weather.data.remote.globe

import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant

class GlobeManifestTest {
    private val real = fixture("globe/manifest.json")

    @Test
    fun `the list of a real run is read`() {
        val forecast = parseGlobeManifest(testJson, real)
        val run = Instant.parse("2026-12-23T00:00:00Z")
        assertEquals(run, forecast.run)
        assertEquals(Instant.parse("2026-12-23T11:39:44Z"), forecast.generatedAt)
        assertTrue("Creative Commons Attribution 4.0" in forecast.attribution)

        val temperature = forecast.layers.getValue(GlobeLayer.Temperature)
        assertEquals(GlobeScale(-80.0, 55.0, isLogarithmic = false), temperature.scale)
        assertEquals(List(17) { run + Duration.ofHours(3L * it) }, temperature.frames.map { it.valid })
        val precipitation = forecast.layers.getValue(GlobeLayer.Precipitation)
        assertEquals(GlobeScale(0.0, 50.0, isLogarithmic = true), precipitation.scale)
        assertEquals(List(16) { run + Duration.ofHours(3L * it) }, precipitation.frames.map { it.valid })
        assertEquals(33, (temperature.frames + precipitation.frames).map { it.file }.toSet().size)
    }

    private fun changed(from: String, to: String): String {
        assertTrue(from in real, from)
        return real.replaceFirst(from, to)
    }

    @Test
    fun `a list that the app does not understand is refused`() {
        for ((from, to) in listOf(
            "\"schema\": 1" to "\"schema\": 2",
            "\"scale\": \"log\"" to "\"scale\": \"cubic\"",
            "\"max\": 55" to "\"max\": -80",
            // The name of a picture is also the name of a file on the phone.
            "t2m_2026122300_000.png" to "../t2m.png",
            "t2m_2026122300_000.png" to "globe/t2m.png",
            "t2m_2026122300_000.png" to "t2m",
        )) assertThrows<IllegalArgumentException>("$from to $to") { parseGlobeManifest(testJson, changed(from, to)) }
        assertThrows<DateTimeException> { parseGlobeManifest(testJson, changed("2026-12-23T00:00:00Z", "yesterday")) }
        assertThrows<SerializationException> { parseGlobeManifest(testJson, changed("\"t2m\"", "\"other\"")) }
        assertThrows<SerializationException> { parseGlobeManifest(testJson, "<html>404</html>") }
        val empty = real.replace(Regex("\"frames\": \\[.*?]", RegexOption.DOT_MATCHES_ALL), "\"frames\": []")
        assertThrows<IllegalArgumentException> { parseGlobeManifest(testJson, empty) }
    }

    @Test
    fun `the pictures are in the order of their time`() {
        val swapped = real.replace("t2m_2026122300_003.png", "swapped").replace("2026-12-23T03:00:00Z", "2026-12-26T00:00:00Z")
            .replace("swapped", "last.png")
        val frames = parseGlobeManifest(testJson, swapped).layers.getValue(GlobeLayer.Temperature).frames
        assertEquals("last.png", frames.last().file)
        assertEquals(frames.sortedBy { it.valid }, frames)
    }
}
