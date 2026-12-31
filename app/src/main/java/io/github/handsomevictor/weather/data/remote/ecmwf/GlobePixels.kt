package io.github.handsomevictor.weather.data.remote.ecmwf

import io.github.handsomevictor.weather.domain.globe.GlobeScale
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.ln1p
import kotlin.math.round

/**
 * Turns the values of ECMWF into the pictures that the shader of the globe reads. The same as tools/globe/pixels.py, which explains what a
 * pixel means. So a picture is the same, whoever has made it.
 */
internal object GlobePixels {
    val TEMPERATURE = GlobeScale(-80.0, 55.0, isLogarithmic = false)
    val PRECIPITATION = GlobeScale(0.0, 50.0, isLogarithmic = true)

    /** @param kelvin on the [grid]. */
    fun temperature(kelvin: FloatArray, grid: EcmwfGrid = EcmwfGrid.Whole): ByteArray {
        require(kelvin.all { it in 150f..350f }) { "No temperatures" }
        return pixels(grid, { kelvin[it] - 273.15f }) { (it + 80f) / 135f }
    }

    /** @param before,after metres since the start of the forecast, 3 hours apart. */
    fun precipitation(before: FloatArray?, after: FloatArray, grid: EcmwfGrid = EcmwfGrid.Whole): ByteArray {
        fun fallen(point: Int) = (after[point] - (before?.get(point) ?: 0f)) * 1000
        // Rounding makes some differences a little smaller than 0. More than that means that the two do not belong together.
        require(after.indices.all { fallen(it) in -1f..2_000f }) { "No precipitation" }
        val wettest = ln1p(50f)
        return pixels(grid, { fallen(it) }) { if (it < DRY_BELOW) 0f else ln1p(it) / wettest }
    }

    /**
     * The points are the corners of the pixels. So a pixel is the mean of its four corners.
     *
     * @param value of a point. The detailed grid has 6.5 million of them, so there is no list of all values.
     */
    private inline fun pixels(grid: EcmwfGrid, value: (Int) -> Float, share: (Float) -> Float): ByteArray {
        val width = grid.width
        val pixels = ByteArray(width * grid.height)
        for (y in 0 until grid.height) {
            val row = y * width
            var left = (value(row) + value(row + width)) / 2
            val first = left
            for (x in 0 until width) {
                // The right corners of the last column are the first column.
                val right = if (x == width - 1) first else (value(row + x + 1) + value(row + width + x + 1)) / 2
                pixels[row + x] = round(255 * share((left + right) / 2).coerceIn(0f, 1f)).toInt().toByte()
                left = right
            }
        }
        return pixels
    }

    /** About the least that a rain gauge measures, see pixels.py. */
    private const val DRY_BELOW = 0.2f
}

/** Of the pictures that are made from it. */
internal val EcmwfGrid.width get() = columns
internal val EcmwfGrid.height get() = rows - 1

/** A PNG file with one byte for each pixel. Android can only write pictures with four. */
internal fun greyPng(pixels: ByteArray, width: Int, height: Int): ByteArray {
    require(pixels.size == width * height)
    // Every row begins with the number of its filter: only the difference to the row above is stored, which is small.
    val rows = ByteArray((width + 1) * height)
    for (y in 0 until height) {
        val start = y * (width + 1)
        rows[start] = UP
        for (x in 0 until width) {
            val above = if (y == 0) 0 else pixels[(y - 1) * width + x].toInt()
            rows[start + 1 + x] = (pixels[y * width + x] - above).toByte()
        }
    }
    val packed = ByteArrayOutputStream()
    val deflater = Deflater(COMPRESSION)
    try {
        DeflaterOutputStream(packed, deflater).use { it.write(rows) }
    } finally {
        deflater.end()
    }

    val file = ByteArrayOutputStream()
    DataOutputStream(file).run {
        fun chunk(name: String, content: ByteArray) {
            val named = name.toByteArray(Charsets.US_ASCII) + content
            writeInt(content.size)
            write(named)
            writeInt(CRC32().apply { update(named) }.value.toInt())
        }
        write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val header = ByteArrayOutputStream()
        DataOutputStream(header).run {
            writeInt(width)
            writeInt(height)
            // 8 bits, grey, and the only ways to pack and to filter that exist. Not interlaced.
            write(byteArrayOf(8, 0, 0, 0, 0))
        }
        chunk("IHDR", header.toByteArray())
        chunk("IDAT", packed.toByteArray())
        chunk("IEND", ByteArray(0))
    }
    return file.toByteArray()
}

private const val UP: Byte = 2

/** More would take longer than it saves. */
private const val COMPRESSION = 4
