package io.github.handsomevictor.weather.data.remote.ecmwf

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.Collections
import javax.imageio.ImageIO

/** The addresses, the parts of the files and the times of ECMWF. */
@RunWith(AndroidJUnit4::class)
class EcmwfGlobeTest : RepositoryTestBase() {
    private val run = Instant.parse("2026-12-29T06:00:00Z")
    private val globe by lazy { EcmwfGlobe(http, server.url("/forecasts/"), testJson, Dispatchers.Default) }

    /** The forecasts that are published, by the end of their folder. */
    private val published = mutableSetOf("20261229/06z", "20261229/00z", "20261228/18z")
    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val temperature by lazy { sampleGrib(run, reference = 250f, step = -2, bits = 9) { row, column -> row / 8 + column / 90 } }
    private val precipitation by lazy { sampleGrib(run, reference = 0f, step = -15, bits = 12) { row, _ -> if (row in 300..400) 400 else 0 } }

    /** The real list, with the lengths of our fields. */
    private val index by lazy {
        fixture("ecmwf/index_2026122906_003.txt").replace("313291", temperature.size.toString()).replace("314124", precipitation.size.toString())
    }

    private fun part(field: ByteArray) = MockResponse.Builder().code(206).body(Buffer().write(field)).build()
    private fun range(start: Int, field: ByteArray) = "bytes=$start-${start + field.size - 1}"

    private fun answer(request: RecordedRequest): MockResponse? {
        val path = request.url.encodedPath
        val range = request.headers["Range"]
        asked += path.substringAfterLast('/') + (range?.let { " $it" } ?: "")
        val folder = path.removePrefix("/forecasts/").removeSuffix("/ifs/0p25/oper/" + path.substringAfterLast('/'))
        return when {
            folder !in published -> null
            path.endsWith("-48h-oper-fc.index") && range == "bytes=0-0" ->
                MockResponse(206, headersOf("Last-Modified", "Tue, 29 Dec 2026 12:27:00 GMT"), "{")
            path.endsWith("/20261229060000-3h-oper-fc.index") -> MockResponse(body = index)
            path.endsWith("/20261229060000-3h-oper-fc.grib2") -> when (range) {
                range(22219105, temperature) -> part(temperature)
                range(12673243, precipitation) -> part(precipitation)
                else -> error("Not a part of the file: $range")
            }
            else -> null
        }
    }

    private fun ecmwf(block: suspend () -> Unit) {
        special = ::answer
        test(block)
    }

    private suspend fun newest(known: String?, now: String) = globe.newest(known?.let(Instant::parse), Instant.parse(now))

    @Test
    fun `it finds the newest forecast, with the names that our own pictures have`() = ecmwf {
        val found = newest(known = null, now = "2026-12-29T12:30:00Z")!!
        assertEquals(run, found.forecast.run)
        assertEquals(Instant.parse("2026-12-29T12:27:00Z"), found.forecast.generatedAt)
        // One byte says that it is there.
        assertEquals(listOf("20261229060000-48h-oper-fc.index bytes=0-0"), asked)

        val temperature = found.forecast.layers.getValue(GlobeLayer.Temperature).frames
        val precipitation = found.forecast.layers.getValue(GlobeLayer.Precipitation).frames
        assertEquals(17 to 16, temperature.size to precipitation.size)
        assertEquals(GlobeFrame(run, "t2m_2026122906_000.png"), temperature.first())
        assertEquals(GlobeFrame(Instant.parse("2026-12-31T06:00:00Z"), "t2m_2026122906_048.png"), temperature.last())
        assertEquals(GlobeFrame(Instant.parse("2026-12-31T03:00:00Z"), "precip_2026122906_045.png"), precipitation.last())
        assertTrue(found.forecast.attribution.startsWith("Copyright © 2026 European Centre"))
        // It is saved like the list from GitHub.
        assertEquals(found.forecast, parseGlobeManifest(testJson, found.json))
    }

    @Test
    fun `the list has the same scales, words and names as the one that our script makes`() = ecmwf {
        published += "20261223/00z"
        val ours = parseGlobeManifest(testJson, fixture("globe/manifest.json"))
        val direct = newest(known = null, now = "2026-12-23T08:00:00Z")!!.forecast
        assertEquals(ours.layers, direct.layers)
        assertEquals(ours.attribution, direct.attribution)
    }

    @Test
    fun `a late forecast is no problem, and a known one is not asked for`() = ecmwf {
        // The one of 12 o'clock is not there yet.
        assertEquals(run, newest(known = "2026-12-29T00:00:00Z", now = "2026-12-29T18:40:00Z")!!.forecast.run)
        assertEquals(listOf("20261229120000-48h-oper-fc.index bytes=0-0", "20261229060000-48h-oper-fc.index bytes=0-0"), asked)
        asked.clear()
        assertNull(newest(known = "2026-12-29T06:00:00Z", now = "2026-12-29T18:40:00Z"))
        assertEquals(1, asked.size)
        asked.clear()
        assertNull(newest(known = "2026-12-29T06:00:00Z", now = "2026-12-29T18:10:00Z"))
        assertEquals(0, asked.size)
    }

    @Test
    fun `when all forecasts are gone, that is a problem and not the newest state`() = ecmwf {
        published.clear()
        for (known in listOf(null, "2026-12-20T06:00:00Z")) {
            val problem = runCatching { newest(known, now = "2026-12-29T18:40:00Z") }.exceptionOrNull()
            assertEquals(404, (problem as HttpStatusException).status)
        }
    }

    @Test
    fun `it knows when a newer forecast can be there`() {
        fun canHaveNewer(run: String, now: String) = EcmwfGlobe.canHaveNewer(Instant.parse(run), Instant.parse(now))
        // They come at 07:34, 12:27, 19:34 and 00:27.
        assertFalse(canHaveNewer("2026-12-29T00:00:00Z", "2026-12-29T12:15:00Z"))
        assertTrue(canHaveNewer("2026-12-29T00:00:00Z", "2026-12-29T12:27:00Z"))
        assertFalse(canHaveNewer("2026-12-29T18:00:00Z", "2026-12-30T06:15:00Z"))
        assertTrue(canHaveNewer("2026-12-29T18:00:00Z", "2026-12-30T07:34:00Z"))
    }

    private fun pixels(picture: ByteArray): ByteArray {
        val image = ImageIO.read(ByteArrayInputStream(picture))
        return image.raster.getDataElements(0, 0, image.width, image.height, null) as ByteArray
    }

    @Test
    fun `a picture needs the list of its step once, and only its own part of the file`() = ecmwf {
        assertArrayEquals(GlobePixels.temperature(readGrib(temperature, run)), pixels(globe.picture(GlobeFrame(run, "t2m_2026122906_003.png"))))
        assertArrayEquals(GlobePixels.precipitation(null, readGrib(precipitation, run)), pixels(globe.picture(GlobeFrame(run, "precip_2026122906_000.png"))))
        assertEquals(
            listOf(
                "20261229060000-3h-oper-fc.index", "20261229060000-3h-oper-fc.grib2 ${range(22219105, temperature)}",
                "20261229060000-3h-oper-fc.grib2 ${range(12673243, precipitation)}",
            ),
            asked,
        )
    }

    @Test
    fun `a server that sends the whole file, or less than asked, is not believed`() = ecmwf {
        val frame = GlobeFrame(run, "t2m_2026122906_003.png")
        for (wrong in listOf(MockResponse(200, body = "GRIB"), MockResponse(206, body = "GRIB"))) {
            special = { if (it.url.encodedPath.endsWith("grib2")) wrong else answer(it) }
            assertThrows(IllegalArgumentException::class.java) { test { globe.picture(frame) } }
        }
        assertThrows(IllegalArgumentException::class.java) { test { globe.picture(GlobeFrame(run, "../weather.db")) } }
    }
}
