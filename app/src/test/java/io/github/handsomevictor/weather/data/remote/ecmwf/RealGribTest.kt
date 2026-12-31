package io.github.handsomevictor.weather.data.remote.ecmwf

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant

/** With real files: every pixel is the same as with the software of ECMWF. tools/globe/direct.py loads them and says how to run this. */
class RealGribTest {
    @Test
    fun `the phone makes the same pictures as our script`() {
        val folder = System.getenv("VAW_GRIB")
        assumeTrue(folder != null)
        val run = Instant.parse(File(folder, "run.txt").readText().trim())
        fun read(name: String, grid: EcmwfGrid = EcmwfGrid.Whole) = readGrib(File(folder, "$name.grib2").readBytes(), run, grid)
        val pictures = mapOf(
            "t2m" to GlobePixels.temperature(read("2t_003")), "precip_000" to GlobePixels.precipitation(null, read("tp_003")),
            "precip_003" to GlobePixels.precipitation(read("tp_003"), read("tp_006")),
            "detailed_t2m" to EcmwfGrid.Detailed.let { GlobePixels.temperature(read("detailed_2t_003", it), it) },
            "detailed_precip" to EcmwfGrid.Detailed.let { GlobePixels.precipitation(read("detailed_tp_003", it), read("detailed_tp_006", it), it) },
        )
        for ((name, pixels) in pictures) {
            val expected = File(folder, "$name.raw").readBytes()
            assertEquals(name, expected.size, pixels.size)
            assertEquals("$name: different pixels", 0, pixels.indices.count { pixels[it] != expected[it] })
        }
        val sizes = pictures.values.map { pixels ->
            val grid = EcmwfGrid.entries.first { it.width * it.height == pixels.size }
            greyPng(pixels, grid.width, grid.height).size
        }
        println("The same pictures as with the software of ECMWF: ${pictures.keys}, $sizes bytes")
    }
}
