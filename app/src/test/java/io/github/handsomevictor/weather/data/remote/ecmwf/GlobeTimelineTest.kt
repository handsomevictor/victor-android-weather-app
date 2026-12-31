package io.github.handsomevictor.weather.data.remote.ecmwf

import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class GlobeTimelineTest {
    private val published = parseGlobeManifest(testJson, fixture("globe/manifest.json"))
    private val all = published.withAllTimes()
    private fun GlobeForecast.frames(layer: GlobeLayer = GlobeLayer.Temperature) = layers.getValue(layer).frames
    private fun GlobeForecast.at(time: String, layer: GlobeLayer = GlobeLayer.Temperature) = frames(layer).single { it.valid == Instant.parse(time) }.file

    @Test
    fun `there are six days before the forecast and six days of it, one picture every three hours`() {
        for ((layer, count) in listOf(GlobeLayer.Temperature to 97, GlobeLayer.Precipitation to 96)) {
            val frames = all.frames(layer)
            assertEquals(count, frames.size)
            assertEquals(published.run - Duration.ofDays(6), frames.first().valid)
            assertTrue(frames.zipWithNext().all { (a, b) -> Duration.between(a.valid, b.valid) == Duration.ofHours(3) })
            // The names in the list of a source stay as they are.
            assertTrue(frames.containsAll(published.frames(layer)))
        }
        assertEquals(published.run + Duration.ofDays(6), all.frames().last().valid)
        assertEquals("t2m_2026122300_144.png", all.frames().last().file)
        assertEquals("precip_2026122300_141.png", all.frames(GlobeLayer.Precipitation).last().file)
    }

    @Test
    fun `what is over comes from the first hours of the forecasts of that time`() {
        assertEquals("t2m_2026122218_003.png", all.at("2026-12-22T21:00:00Z"))
        assertEquals("t2m_2026122218_000.png", all.at("2026-12-22T18:00:00Z"))
        assertEquals("precip_2026122212_003.png", all.at("2026-12-22T15:00:00Z", GlobeLayer.Precipitation))
        assertEquals("t2m_2026121700_000.png", all.at("2026-12-17T00:00:00Z"))
    }

    /** Otherwise the past would be loaded again with every forecast. */
    @Test
    fun `a picture of the past keeps its name in the next forecasts`() {
        val next = published.copy(run = published.run + Duration.ofHours(6), layers = published.layers.mapValues { (_, it) -> it.copy(frames = emptyList()) })
        val before = published.run
        for (layer in GlobeLayer.entries) {
            val (old, new) = listOf(all, next.withAllTimes()).map { forecast -> forecast.frames(layer).filter { it.valid < before }.toSet() }
            assertEquals(46, (old intersect new).size)
            // The first six hours of this forecast are the past of the next one, with the same pictures.
            assertEquals(all.frames(layer).filter { it.valid == before }, next.withAllTimes().frames(layer).filter { it.valid == before })
        }
    }

    @Test
    fun `only two days are loaded without a question`() {
        val soon = all.frames().filter(all::isSoon)
        assertEquals(published.frames(), soon)
        assertEquals(GlobeFrame(published.run, "t2m_2026122300_000.png"), soon.first())
    }
}
