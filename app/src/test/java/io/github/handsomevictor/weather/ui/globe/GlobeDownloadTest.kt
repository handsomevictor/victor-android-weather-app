package io.github.handsomevictor.weather.ui.globe

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.ecmwf.withAllTimes
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.globe.GlobeDownload.Phase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class GlobeDownloadTest {
    private val forecast = parseGlobeManifest(testJson, fixture("globe/manifest.json")).withAllTimes()
    private val all = forecast.layers.values.flatMap { layer -> layer.frames.map { it.file } }.toSet()
    private val noon = Instant.parse("2026-12-23T12:10:00Z")

    private fun state(saved: Set<String>, isRunning: Boolean = false, isWanted: Boolean = false, isOffline: Boolean = false, problem: FailureReason? = null) =
        globeDownload(forecast, saved, isRunning, isWanted, isOffline, problem)

    /** What was measured: 73 MB for everything, and 41 MB for what is new in every forecast. */
    @Test
    fun `the button says how much is missing`() {
        assertEquals(193, all.size)
        assertEquals(GlobeDownload(Phase.Possible, total = 193, missing = 193, megabytes = 73), state(emptySet()))
        val past = forecast.layers.values.flatMap { layer -> layer.frames.filter { it.valid < forecast.run }.map { it.file } }.toSet()
        assertEquals(41, state(past).megabytes)
        assertEquals(GlobeDownload(Phase.Possible, total = 193, missing = 1, megabytes = 1), state(all - all.first()))
        // Something else on the phone does not count.
        assertEquals(193, state(setOf("another.png")).missing)
    }

    @Test
    fun `the phases`() {
        val some = all.take(50).toSet()
        assertEquals(Phase.Running, state(some, isRunning = true, isWanted = true).phase)
        assertEquals(Phase.Waiting, state(some, isWanted = true, isOffline = true, problem = FailureReason.NoConnection).phase)
        assertEquals(Phase.Possible, state(some, isOffline = true).phase)
        assertEquals(Phase.Incomplete, state(some, problem = FailureReason.SourceError).phase)
        // For example when the last ones came because the user looked at them.
        assertEquals(Phase.Done, state(all, problem = FailureReason.SourceError).phase)
    }

    @Test
    fun `the layer on the screen comes first, and there the times that are close to now`() {
        val missing = forecast.missing(emptySet(), GlobeLayer.Precipitation, noon)
        assertEquals(all, missing.map { it.file }.toSet())
        assertEquals(List(96) { true } + List(97) { false }, missing.map { it.file.startsWith("precip") })
        val distances = missing.take(96).map { Duration.between(noon, it.valid).abs() }
        assertEquals(distances.sorted(), distances)
        val saved = missing.take(3).map { it.file }.toSet()
        assertEquals(missing.drop(3), forecast.missing(saved, GlobeLayer.Precipitation, noon))
    }

    private val frames = List(40) { GlobeFrame(noon, "$it") }
    private val asked = mutableListOf<String>()

    @Test
    fun `four at a time, and everyone once`() = runTest {
        var active = 0
        var most = 0
        assertNull(
            downloadAll(frames) {
                asked += it.file
                most = maxOf(most, ++active)
                delay(10L + it.file.toInt() % 7)
                active--
            },
        )
        assertEquals(frames.map { it.file }, asked)
        assertEquals(4, most)
    }

    @Test
    fun `one that nobody has does not stop the others`() = runTest {
        val problem = downloadAll(frames) {
            asked += it.file
            delay(10)
            if (it.file.toInt() % 5 == 0) throw HttpStatusException(404)
        }
        assertEquals(40, asked.size)
        assertEquals(FailureReason.SourceError, problem)
    }

    @Test
    fun `when none comes any more, it does not go on`() = runTest {
        val problem = downloadAll(frames) {
            asked += it.file
            delay(10)
            if (it.file.toInt() >= 10) throw HttpStatusException(503)
        }
        assertEquals(FailureReason.SourceError, problem)
        assertTrue(asked.size in 18..21, "${asked.size}")
    }

    @Test
    fun `without a network it stops at once`() = runTest {
        val problem = downloadAll(frames) {
            asked += it.file
            delay(10)
            throw NoNetworkException()
        }
        assertEquals(FailureReason.NoConnection, problem)
        assertEquals(4, asked.size)
    }

    @Test
    fun `when the user stops it, nothing goes on`() = runTest {
        val job = launch {
            downloadAll(frames) {
                asked += it.file
                delay(10)
            }
        }
        delay(15)
        job.cancel(CancellationException("stopped"))
        delay(1_000)
        assertEquals(8, asked.size)
    }
}
