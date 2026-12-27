package io.github.handsomevictor.weather.domain.globe

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class GlobeForecastTest {
    private val run = Instant.parse("2026-12-23T00:00:00Z")
    private val temperature = GlobeScale(-80.0, 55.0, isLogarithmic = false)
    private val precipitation = GlobeScale(0.0, 50.0, isLogarithmic = true)
    private val pictures = GlobePictures(temperature, List(17) { GlobeFrame(run.plusSeconds(it * 10_800L), "$it.png") })

    /** The same numbers as in tools/tests/test_globe_pixels.py. */
    @Test
    fun `a pixel means the same as in the tool that makes the pictures`() {
        for ((pixel, celsius) in mapOf(0 to -80.0, 151 to 0.0, 255 to 55.0)) assertEquals(celsius, temperature.valueAt(pixel / 255.0), 0.27)
        for ((pixel, millimetres) in mapOf(0 to 0.0, 45 to 1.0, 116 to 5.0, 156 to 10.0, 255 to 50.0)) {
            assertEquals(millimetres, precipitation.valueAt(pixel / 255.0), 0.01 + millimetres * 0.02)
            assertEquals(pixel / 255.0, precipitation.shareOf(millimetres), 0.003)
        }
        assertEquals(1.0, temperature.shareOf(80.0))
        assertEquals(0.0, temperature.shareOf(-90.0))
    }

    @Test
    fun `the temperature is that of the nearer picture, the precipitation that of the three hours around now`() {
        fun index(time: String, layer: GlobeLayer) = pictures.indexAt(Instant.parse(time), layer)
        assertEquals(4, index("2026-12-23T13:29:00Z", GlobeLayer.Temperature))
        assertEquals(5, index("2026-12-23T13:31:00Z", GlobeLayer.Temperature))
        assertEquals(4, index("2026-12-23T14:59:00Z", GlobeLayer.Precipitation))
        assertEquals(5, index("2026-12-23T15:00:00Z", GlobeLayer.Precipitation))
        // An old forecast that has ended, and a clock that is wrong.
        assertEquals(16, index("2026-12-26T00:00:00Z", GlobeLayer.Temperature))
        assertEquals(0, index("2026-12-22T00:00:00Z", GlobeLayer.Precipitation))
    }

    @Test
    fun `a moment between two pictures has a position between them`() {
        val start = run.epochSecond.toDouble()
        assertEquals(0.0, pictures.positionAt(start))
        assertEquals(2.5, pictures.positionAt(start + 2.5 * 10_800), 1e-9)
        assertEquals(16.0, pictures.positionAt(start + 48 * 3_600))
        assertEquals(start + 2.5 * 10_800, pictures.secondsAt(2.5), 1e-6)
        assertEquals(start + 48 * 3_600, pictures.secondsAt(16.0))
        // Outside of the forecast it is the first or the last picture.
        assertEquals(0.0, pictures.positionAt(start - 1))
        assertEquals(16.0, pictures.positionAt(start + 1e6))
        assertEquals(start, pictures.secondsAt(-1.0))
        assertEquals(start + 48 * 3_600, pictures.secondsAt(99.0))
    }

    @Test
    fun `a forecast is old after a day`() {
        val forecast = GlobeForecast(run, run.plusSeconds(27_000), "ECMWF", emptyMap())
        assertFalse(forecast.isOld(Instant.parse("2026-12-24T07:30:00Z")))
        assertTrue(forecast.isOld(Instant.parse("2026-12-24T07:31:00Z")))
    }
}
