package io.github.handsomevictor.weather.data.remote.ecmwf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.Instant
import javax.imageio.ImageIO
import kotlin.random.Random

/** From the bytes of ECMWF to a picture. */
class GribTest {
    private val run = Instant.parse("2026-12-29T06:00:00Z")

    /** A quarter of a degree more with every row, and a little more with every column. */
    private val temperature by lazy { sampleGrib(run, reference = 220f, step = -2, bits = 9) { row, column -> row / 2 + column / 90 } }
    private val precipitation by lazy { sampleGrib(run, reference = 0f, step = -15, bits = 12) { row, _ -> if (row in 300..400) 400 else 0 } }

    @Test
    fun `the values are at their places`() {
        val kelvin = readGrib(temperature, run)
        assertEquals(EcmwfGrid.Whole.points, kelvin.size)
        fun at(latitude: Double, longitude: Double) = kelvin[((90 - latitude) * 4).toInt() * EcmwfGrid.Whole.columns + ((longitude + 180) * 4).toInt()]
        assertEquals(220f, at(90.0, -180.0), 0f)
        assertEquals(220f + 0.25f * (360 / 2 + 720 / 90), at(0.0, 0.0), 0f)
        assertEquals(220f + 0.25f * (720 / 2 + 1439 / 90), at(-90.0, 179.75), 0f)
    }

    @Test
    fun `a pixel is the mean of its four corners, also at 180 degrees`() {
        val pixels = GlobePixels.temperature(readGrib(temperature, run))
        fun celsius(row: Int, column: Int) = GlobePixels.TEMPERATURE.valueAt((pixels[row * EcmwfGrid.Whole.width + column].toInt() and 0xFF) / 255.0)
        fun corner(row: Int, column: Int) = 220 + 0.25 * (row / 2 + column % EcmwfGrid.Whole.columns / 90) - 273.15
        for ((row, column) in listOf(0 to 0, 164 to 729, 719 to 1438, 400 to 1439)) {
            val mean = listOf(corner(row, column), corner(row + 1, column), corner(row, column + 1), corner(row + 1, column + 1)).average()
            // Half a step of the pixels.
            assertEquals("$row $column", mean, celsius(row, column), 0.27)
        }
    }

    @Test
    fun `the detailed grid has the same places, with a point every tenth of a degree`() {
        val grid = EcmwfGrid.Detailed
        val message = sampleGrib(run, reference = 220f, step = -2, bits = 9, grid) { row, column -> row / 5 + column / 225 }
        val kelvin = readGrib(message, run, grid)
        fun at(latitude: Int, longitude: Int) = kelvin[(90 - latitude) * 10 * grid.columns + (longitude + 180) * 10]
        assertEquals(220f, at(90, -180), 0f)
        assertEquals(220f + 0.25f * (900 / 5 + 1800 / 225), at(0, 0), 0f)
        val pixels = GlobePixels.temperature(kelvin, grid)
        assertEquals(3600 * 1800, pixels.size)
        val equator = GlobePixels.TEMPERATURE.valueAt((pixels[900 * 3600 + 1800].toInt() and 0xFF) / 255.0)
        assertEquals(220 + 0.25 * (900 / 5 + 1800 / 225) - 273.15, equator, 0.27)
        // One grid is never taken for the other one.
        assertThrows(IllegalArgumentException::class.java) { readGrib(message, run) }
        assertThrows(IllegalArgumentException::class.java) { readGrib(temperature, run, grid) }
    }

    @Test
    fun `anything else is refused`() {
        fun changed(at: Int, value: Int) = temperature.copyOf().also { it[at] = value.toByte() }
        for ((name, wrong) in mapOf(
            "another run" to { readGrib(temperature, run.plusSeconds(6 * 3600)) },
            "no GRIB" to { readGrib("<html>Not found</html>".toByteArray(), run) },
            "nothing" to { readGrib(ByteArray(0), run) },
            "GRIB1" to { readGrib(changed(7, 1), run) },
            "half of it" to { readGrib(temperature.copyOf(temperature.size / 2), run) },
            // Section 3 begins after 16 + 21 + 17 bytes.
            "another grid" to { readGrib(changed(16 + 21 + 17 + 33, 0), run) },
        )) assertThrows(name, IllegalArgumentException::class.java) { wrong() }
        // A field that is something else.
        assertThrows(IllegalArgumentException::class.java) { GlobePixels.temperature(readGrib(precipitation, run)) }
        assertThrows(IllegalArgumentException::class.java) { GlobePixels.precipitation(readGrib(temperature, run), readGrib(precipitation, run)) }
    }

    @Test
    fun `the precipitation is what falls in the three hours, and very little counts as nothing`() {
        fun grid(metres: Float) = FloatArray(EcmwfGrid.Whole.points) { metres }
        fun millimetres(before: Float, after: Float) = GlobePixels.precipitation(grid(before), grid(after)).distinct().single().let {
            GlobePixels.PRECIPITATION.valueAt((it.toInt() and 0xFF) / 255.0)
        }
        assertEquals(5.0, millimetres(0.010f, 0.015f), 0.1)
        assertEquals(0.0, millimetres(0.010f, 0.01012f), 0.0)
        // Rounded by ECMWF.
        assertEquals(0.0, millimetres(0.010f, 0.0098f), 0.0)
        assertEquals(50.0, millimetres(0f, 0.2f), 0.001)
    }

    @Test
    fun `a picture is a PNG file with exactly these pixels`() {
        val random = Random(1)
        for ((width, height) in listOf(1 to 1, 7 to 3, EcmwfGrid.Whole.width to EcmwfGrid.Whole.height)) {
            val pixels = random.nextBytes(width * height)
            val image = ImageIO.read(ByteArrayInputStream(greyPng(pixels, width, height)))
            assertEquals(width to height, image.width to image.height)
            assertArrayEquals(pixels, image.raster.getDataElements(0, 0, width, height, null) as ByteArray)
        }
    }

    /** Real data does not use all ways to store a block. So this test packs random numbers in every possible way. */
    @Test
    fun `every way to pack a block can be read`() {
        val random = Random(20261229)
        repeat(300) { round ->
            val bits = random.nextInt(1, 21)
            val block = listOf(8, 16, 32, 64).random(random)
            val interval = listOf(1, 3, 64, 128, 200).random(random)
            val count = block * random.nextInt(1, 300)
            val numbers = numbers(count, bits, random)
            val packed = Packer(bits, block, interval, random).pack(numbers)
            val read = Ccsds(packed, 0, packed.size).read(count, bits, block, interval).copyOf(count)
            assertArrayEquals("$round: $count numbers of $bits bits, $block, $interval", numbers, read)
        }
    }

    /** Long calm parts, slow changes and jumps. */
    private fun numbers(count: Int, bits: Int, random: Random): IntArray {
        val max = (1 shl bits) - 1
        var last = random.nextInt(max + 1)
        var kind = 0
        return IntArray(count) {
            if (random.nextInt(150) == 0) kind = random.nextInt(4)
            last = when (kind) {
                0 -> last
                1 -> (last + random.nextInt(-1, 2)).coerceIn(0, max)
                2 -> (last + random.nextInt(-20, 21)).coerceIn(0, max)
                else -> random.nextInt(max + 1)
            }
            last
        }
    }
}
