package io.github.handsomevictor.weather.data.remote.ecmwf

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.time.Instant
import java.time.ZoneOffset
import kotlin.random.Random

/**
 * A message as ECMWF sends it, made here because the repository holds no binaries. tools/globe/direct.py checks real ones.
 *
 * @param step between two numbers is this power of 2.
 * @param value of a point, by its row from the North Pole and its column from 180 degrees west.
 */
internal fun sampleGrib(
    run: Instant, reference: Float, step: Int, bits: Int, grid: EcmwfGrid = EcmwfGrid.Whole, value: (row: Int, column: Int) -> Int,
): ByteArray {
    val numbers = IntArray(grid.points) { value(it / grid.columns, it % grid.columns) }
    val data = Packer(bits, block = 32, interval = 128, Random(1)).pack(numbers)
    val sections = ByteArrayOutputStream()
    fun section(number: Int, length: Int, content: DataOutputStream.() -> Unit) {
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).content() }.toByteArray()
        DataOutputStream(sections).run {
            writeInt(length)
            writeByte(number)
            write(bytes.copyOf(length - 5))
        }
    }
    section(1, 21) {
        val start = run.atZone(ZoneOffset.UTC)
        write(ByteArray(7))
        writeShort(start.year)
        for (part in listOf(start.monthValue, start.dayOfMonth, start.hour, start.minute, start.second)) writeByte(part)
    }
    section(2, 17) {}
    section(3, 72) {
        write(ByteArray(25))
        writeInt(grid.columns)
        writeInt(grid.rows)
        write(ByteArray(8))
        writeInt(90_000_000)
        writeInt(180_000_000)
    }
    section(4, 34) {}
    section(5, 25) {
        writeInt(numbers.size)
        writeShort(42)
        writeFloat(reference)
        writeShort(if (step < 0) 0x8000 or -step else step)
        writeShort(0)
        writeByte(bits)
        writeByte(0)
        writeByte(14)
        writeByte(32)
        writeShort(128)
    }
    section(6, 6) { writeByte(255) }
    section(7, 5 + data.size) { write(data) }
    val message = ByteArrayOutputStream()
    DataOutputStream(message).run {
        write("GRIB".toByteArray())
        writeInt(2)
        writeLong(16L + sections.size() + 4)
        write(sections.toByteArray())
        write("7777".toByteArray())
    }
    return message.toByteArray()
}

/** The other direction, from the text of the standard: the differences of an interval, and then each block in one of the possible ways. */
internal class Packer(private val bits: Int, private val block: Int, private val interval: Int, private val random: Random) {
    private val out = StringBuilder()
    private val idBits = if (bits > 16) 5 else if (bits > 8) 4 else 3
    private val max = (1 shl bits) - 1

    private fun write(value: Int, count: Int) = repeat(count) { out.append(if (value shr (count - 1 - it) and 1 == 1) '1' else '0') }
    private fun zeros(count: Int) = repeat(count) { out.append('0') }.also { out.append('1') }

    fun pack(values: IntArray): ByteArray {
        // The last block is full, too.
        val numbers = values.copyOf((values.size + block - 1) / block * block).also { it.fill(values.last(), values.size) }
        for (start in numbers.indices step block * interval) {
            val part = numbers.copyOfRange(start, minOf(start + block * interval, numbers.size))
            interval(part, codes(part))
        }
        while (out.length % 8 != 0) out.append('0')
        return ByteArray(out.length / 8) { out.substring(it * 8, it * 8 + 8).toInt(2).toByte() }
    }

    private fun codes(part: IntArray) = IntArray(part.size) { i ->
        if (i == 0) return@IntArray 0
        val (last, difference) = part[i - 1] to part[i] - part[i - 1]
        val room = minOf(last, max - last)
        when {
            difference in 0..room -> 2 * difference
            difference in -room..0 -> -2 * difference - 1
            else -> room + maxOf(difference, -difference)
        }
    }

    private fun interval(part: IntArray, codes: IntArray) {
        val blocks = part.size / block
        var next = 0
        while (next < blocks) {
            val isFirst = next == 0
            val own = codes.copyOfRange(next * block + if (isFirst) 1 else 0, (next + 1) * block)
            fun first() = if (isFirst) write(part[0], bits) else Unit
            var empty = 0
            while (next + empty < blocks && (empty == 0 || (next + empty) % 64 != 0) && (0 until block).all { codes[(next + empty) * block + it] == 0 }) empty++
            if (empty > 0 && random.nextInt(5) > 0) {
                write(0, idBits + 1)
                first()
                val isRest = empty > 4 && (next + empty == interval || (next + empty) % 64 == 0)
                zeros(if (isRest) 4 else if (empty < 5) empty - 1 else empty)
                next += empty
                continue
            }
            val small = own.all { it < 12 }
            val low = random.nextInt(0, (1 shl idBits) - 2)
            when {
                small && random.nextBoolean() -> {
                    write(0, idBits)
                    write(1, 1)
                    first()
                    val all = if (isFirst) intArrayOf(0) + own else own
                    for (i in all.indices step 2) (all[i] + all[i + 1]).let { sum -> zeros(sum * (sum + 1) / 2 + all[i + 1]) }
                }
                own.all { it shr low < 40 } -> {
                    write(low + 1, idBits)
                    first()
                    for (code in own) zeros(code shr low)
                    for (code in own) write(code and ((1 shl low) - 1), low)
                }
                else -> {
                    write((1 shl idBits) - 1, idBits)
                    first()
                    for (code in own) write(code, bits)
                }
            }
            next++
        }
    }
}
