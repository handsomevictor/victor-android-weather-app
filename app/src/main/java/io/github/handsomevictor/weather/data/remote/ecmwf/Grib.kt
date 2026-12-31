package io.github.handsomevictor.weather.data.remote.ecmwf

import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.pow

/** The grids of ECMWF: rows from the North to the South Pole, and in each row the points from 180 degrees west to the east. */
internal enum class EcmwfGrid(val columns: Int, val rows: Int) {
    /** A point every 0.25 degrees, 28 km at the equator. */
    Whole(1440, 721),

    /** Every 0.1 degrees, 11 km at the equator. */
    Detailed(3600, 1801),
    ;

    val points get() = columns * rows
}

/**
 * The values of one GRIB2 message, the format of the weather services. Reads exactly what ECMWF sends for the whole Earth, and checks it: a
 * wrong grid would still give a picture that looks fine. docs/api-notes.md has the sources of the format.
 *
 * Throws an IllegalArgumentException for everything else.
 */
internal fun readGrib(message: ByteArray, run: Instant, grid: EcmwfGrid = EcmwfGrid.Whole): FloatArray = try {
    read(ByteBuffer.wrap(message), run, grid)
} catch (_: IndexOutOfBoundsException) {
    throw IllegalArgumentException("The message ends too early")
}

private fun read(message: ByteBuffer, run: Instant, grid: EcmwfGrid): FloatArray {
    fun byte(at: Int) = message.get(at).toInt() and 0xFF
    fun short(at: Int) = message.getShort(at).toInt() and 0xFFFF
    /** The first bit is the sign, and the others are the number. */
    fun signed(at: Int) = short(at).let { if (it and 0x8000 != 0) -(it and 0x7FFF) else it }

    require(message.getInt(0) == GRIB && byte(7) == 2) { "No GRIB2" }
    var isOurGrid = false
    var packing: Packing? = null
    var at = 16
    while (message.getInt(at) != END) {
        val length = message.getInt(at)
        require(length >= 5) { "A section without a length" }
        when (byte(at + 4)) {
            1 -> {
                val start = LocalDateTime.of(short(at + 12), byte(at + 14), byte(at + 15), byte(at + 16), byte(at + 17)).toInstant(ZoneOffset.UTC)
                require(start == run) { "The forecast of $start instead of $run" }
            }
            3 -> isOurGrid = short(at + 12) == 0 && message.getInt(at + 30) == grid.columns && message.getInt(at + 34) == grid.rows &&
                message.getInt(at + 46) == 90_000_000 && message.getInt(at + 50) == 180_000_000 && byte(at + 71) == 0
            5 -> {
                require(message.getInt(at + 5) == grid.points) { "Another number of points" }
                val bits = byte(at + 19)
                // Bytes in the usual order, and differences instead of the numbers. The rest is about the memory of the sender.
                require(bits == 0 || short(at + 9) == CCSDS && byte(at + 21) and 2.inv() == 12) { "Another way of packing" }
                packing = Packing(
                    reference = message.getFloat(at + 11).toDouble(), step = 2.0.pow(signed(at + 15)), scale = 10.0.pow(-signed(at + 17)),
                    bits, block = if (bits == 0) 0 else byte(at + 22), interval = if (bits == 0) 0 else short(at + 23),
                )
            }
            6 -> require(byte(at + 5) == NO_GAPS) { "Values are missing" }
            7 -> {
                require(isOurGrid) { "Another grid" }
                val numbers = requireNotNull(packing) { "No packing" }.unpack(message.array(), at + 5, at + length, grid.points)
                return numbers
            }
        }
        at += length
    }
    throw IllegalArgumentException("No values")
}

private class Packing(val reference: Double, val step: Double, val scale: Double, val bits: Int, val block: Int, val interval: Int) {
    fun unpack(bytes: ByteArray, start: Int, end: Int, points: Int): FloatArray {
        // Everywhere the same, such as the precipitation at the start.
        if (bits == 0) return FloatArray(points) { (reference * scale).toFloat() }
        val numbers = Ccsds(bytes, start, end).read(points, bits, block, interval)
        return FloatArray(points) { ((reference + numbers[it] * step) * scale).toFloat() }
    }
}

private const val GRIB = 0x47524942
private const val END = 0x37373737
private const val CCSDS = 42
private const val NO_GAPS = 255

/**
 * The lossless compression of the space agencies, CCSDS 121.0-B. Each number is stored as its difference to the one before, and each block of
 * them in the way that needs the fewest bits.
 */
internal class Ccsds(private val bytes: ByteArray, private var at: Int, private val end: Int) {
    /** The bits that are read, but not used yet. */
    private var buffer = 0L
    private var left = 0

    private fun bits(count: Int): Int {
        while (left < count) {
            if (at >= end) throw IndexOutOfBoundsException()
            buffer = buffer shl 8 or (bytes[at++].toLong() and 0xFF)
            left += 8
        }
        left -= count
        return (buffer ushr left).toInt() and ((1L shl count) - 1).toInt()
    }

    /** How many zeros come before the next one. */
    private fun zeros(): Int {
        var count = 0
        while (true) {
            if (left == 0) {
                if (at >= end) throw IndexOutOfBoundsException()
                buffer = bytes[at++].toLong() and 0xFF
                left = 8
            }
            val rest = buffer and ((1L shl left) - 1)
            if (rest == 0L) {
                count += left
                left = 0
            } else {
                val leading = rest.countLeadingZeroBits() - (64 - left)
                left -= leading + 1
                return count + leading
            }
        }
    }

    /**
     * @param block how many numbers are stored in the same way.
     * @param interval after so many blocks comes a number that is stored as it is.
     */
    fun read(count: Int, bits: Int, block: Int, interval: Int): IntArray {
        require(bits in 1..24 && block in intArrayOf(8, 16, 32, 64) && interval in 1..4096) { "Impossible packing" }
        val numbers = IntArray(count + block * interval)
        val idBits = if (bits > 16) 5 else if (bits > 8) 4 else 3
        val uncompressed = (1 shl idBits) - 1
        var next = 0
        while (next < count) {
            val start = next
            while (next < start + block * interval && next < count) {
                val isFirst = next == start
                val stop = next + block
                val id = bits(idBits)
                if (id == uncompressed) {
                    while (next < stop) numbers[next++] = bits(bits)
                    continue
                }
                val isPairs = id == 0 && bits(1) == 1
                if (isFirst) numbers[next++] = bits(bits)
                when {
                    isPairs -> pairs(numbers, next, stop)
                    id == 0 -> {
                        // Blocks that contain only zeros.
                        val done = (stop - block - start) / block
                        val code = zeros() + 1
                        val blocks = if (code == REST) minOf(interval - done, SEGMENT - done % SEGMENT) else if (code > REST) code - 1 else code
                        numbers.fill(0, next, stop + (blocks - 1) * block)
                        next = stop + (blocks - 1) * block
                        continue
                    }
                    else -> {
                        val low = id - 1
                        for (i in next until stop) numbers[i] = zeros() shl low
                        if (low > 0) for (i in next until stop) numbers[i] += bits(low)
                    }
                }
                next = stop
            }
            undoDifferences(numbers, start, minOf(next, start + block * interval), max = (1 shl bits) - 1)
        }
        return numbers
    }

    /** Two small numbers in one code. */
    private fun pairs(numbers: IntArray, from: Int, stop: Int) {
        var next = from
        while (next < stop) {
            val code = zeros()
            var sum = 0
            while ((sum + 1) * (sum + 2) / 2 <= code) sum++
            val second = code - sum * (sum + 1) / 2
            // The first number of an interval has no partner, and its place in the pair stays empty.
            if ((stop - next) % 2 == 0) numbers[next++] = sum - second
            numbers[next++] = second
        }
    }

    /** Small differences up and down take turns: 0, -1, 1, -2, 2. Where one side has no room any more, all others go to the other side. */
    private fun undoDifferences(numbers: IntArray, start: Int, stop: Int, max: Int) {
        val middle = max / 2 + 1
        var last = numbers[start]
        for (i in start + 1 until stop) {
            val code = numbers[i]
            val room = if (last and middle == 0) last else max - last
            last = when {
                (code + 1) / 2 <= room -> last + if (code and 1 == 0) code / 2 else -(code + 1) / 2
                last and middle == 0 -> code
                else -> max - code
            }
            numbers[i] = last
        }
    }

    private companion object {
        /** This code means: all blocks up to the end of the segment. */
        const val REST = 5
        const val SEGMENT = 64
    }
}
