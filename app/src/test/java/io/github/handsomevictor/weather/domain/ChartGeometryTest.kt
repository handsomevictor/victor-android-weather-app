package io.github.handsomevictor.weather.domain

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.arbitrary.numericFloat
import io.kotest.property.arbitrary.orNull
import io.kotest.property.arbitrary.pair
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.min

class ChartGeometryTest {
    private val start = Instant.parse("2026-12-23T12:00:00Z")
    private fun hours(temperatures: List<Double?>, probabilities: List<Int?>) =
        temperatures.zip(probabilities).mapIndexed { i, (t, p) -> ChartHour(start.plusSeconds(i * 3_600L), t, p) }

    /** The hours of the design. */
    private val design = hours(listOf(6.0, 6.0, 7.0, 7.0, 6.0, 5.0, 4.0, 4.0), listOf(10, 70, 90, 80, 40, 20, 10, 10))

    private fun assertClose(expected: List<Double>, actual: List<Float?>) =
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a!!.toDouble(), 0.06, "$expected, but was $actual") }

    private fun check(chart: ChartGeometry, x: List<Double>, line: List<Double>, bars: List<Double>, label: Float) {
        assertClose(x, chart.slots.map { it.x })
        assertClose(line, chart.slots.map { it.temperatureY })
        assertClose(bars, chart.slots.map { it.barTop })
        assertEquals(label, chart.labelBaseline)
    }

    /** The coordinates are copied from design/widgets-dark.html. */
    @Tag("core")
    @Test
    fun `matches the design in 4x3, 4x2 and the small sizes`() {
        check(
            chartGeometry(design, 324f, 186f), label = 180f,
            x = listOf(16.0, 57.7, 99.4, 141.1, 182.9, 224.6, 266.3, 308.0),
            line = listOf(50.7, 50.7, 30.0, 30.0, 50.7, 71.3, 92.0, 92.0),
            bars = listOf(148.4, 126.8, 119.6, 123.2, 137.6, 144.8, 148.4, 148.4),
        )
        check(
            chartGeometry(design, 328f, 106f), label = 102f,
            x = listOf(16.0, 58.3, 100.6, 142.9, 185.1, 227.4, 269.7, 312.0),
            line = listOf(31.3, 31.3, 22.0, 22.0, 31.3, 40.7, 50.0, 50.0),
            bars = listOf(83.8, 70.6, 66.2, 68.4, 77.2, 81.6, 83.8, 83.8),
        )
    }

    @Test
    fun `a range of less than three degrees is drawn as three degrees`() {
        val chart = chartGeometry(hours(listOf(10.0, 11.0), listOf(0, 0)), 324f, 186f)
        // One of three degrees, in the middle of the 62 dp between 30 and 92.
        assertEquals(62 / 3f, chart.slots[0].temperatureY!! - chart.slots[1].temperatureY!!, 0.01f)
        assertEquals(61f, (chart.slots[0].temperatureY!! + chart.slots[1].temperatureY!!) / 2, 0.01f)
        assertEquals(61f, chartGeometry(hours(List(8) { 10.0 }, List(8) { 0 }), 324f, 186f).slots[3].temperatureY!!, 0.01f)
    }

    @Test
    fun `the smallest range can be larger`() {
        val chart = chartGeometry(hours(listOf(10.0, 11.0), listOf(0, 0)), 324f, 186f, smallestRange = 5.0)
        assertEquals(62 / 5f, chart.slots[0].temperatureY!! - chart.slots[1].temperatureY!!, 0.01f)
    }

    @Test
    fun `the additional room is only for the line`() {
        val hours = hours(listOf(2.0, 10.0), listOf(100, 0))
        val (usual, high) = chartGeometry(hours, 324f, 106f) to chartGeometry(hours, 324f, 196f, moreLine = 90f)
        fun ChartGeometry.line() = slots[0].temperatureY!! - slots[1].temperatureY!!
        assertEquals(28f, usual.line(), 0.01f)
        assertEquals(118f, high.line(), 0.01f)
        assertEquals(usual.baseline - usual.slots[0].barTop!!, high.baseline - high.slots[0].barTop!!, 0.01f)
        assertEquals(usual.slots[1].temperatureY!!, high.slots[1].temperatureY!!, 0.01f)
        assertEquals(usual.height - usual.baseline, high.height - high.baseline, 0.01f)
    }

    @Test
    fun `negative temperatures`() {
        val chart = chartGeometry(hours(listOf(-12.0, -4.0, 2.0), listOf(0, 0, 0)), 324f, 186f)
        assertClose(listOf(92.0, 56.57, 30.0), chart.slots.map { it.temperatureY })
    }

    @Test
    fun `no probability at all still shows short bars`() {
        val chart = chartGeometry(hours(List(8) { 5.0 }, List(8) { 0 }), 324f, 186f)
        assertTrue(chart.slots.all { it.barTop == chart.baseline - 2f })
    }

    @Test
    fun `fewer than eight hours keep their place, and unknown values are left out`() {
        val chart = chartGeometry(hours(listOf(6.0, null, 7.0), listOf(null, 50, 60)), 324f, 186f)
        assertEquals(3, chart.slots.size)
        assertEquals(99.4f, chart.slots[2].x, 0.06f)
        assertNull(chart.slots[1].temperatureY)
        assertNull(chart.slots[0].barTop)
        assertEquals(emptyList<ChartSlot>(), chartGeometry(emptyList(), 324f, 186f).slots)
    }

    @Test
    fun `everything stays inside, whatever the size and the weather`() = runBlocking<Unit> {
        val weather = Arb.list(Arb.pair(Arb.numericDouble(-60.0, 60.0).orNull(0.1), Arb.int(0..100).orNull(0.1)), 0..8)
        checkAll(weather, Arb.numericFloat(120f, 900f), Arb.numericFloat(60f, 500f), Arb.numericFloat(11f, 14.5f)) { values, width, height, textSize ->
            val chart = chartGeometry(hours(values.map { it.first }, values.map { it.second }), width, height, textSize = textSize)
            val lines = chart.slots.mapNotNull { it.temperatureY }
            val bars = chart.slots.mapNotNull { it.barTop }
            assertTrue(chart.slots.all { it.x in 15.99f..width - 15.99f })
            // The numbers have room above the line, the labels below the bars, and bars never touch the line.
            val numberWidth = min(2.6f * textSize, (width - 32) / 7 - 3)
            val numbers = chart.slots.mapNotNull { slot -> chart.numberBaseline(slot, numberWidth)?.let { slot to it } }
            assertTrue(numbers.all { (_, y) -> y - textSize >= 0 }, "number above the edge in $height")
            // The line passes below both lower corners of every number.
            for ((slot, y) in numbers) for (side in listOf(-1, 1)) {
                val next = chart.slots.getOrNull(chart.slots.indexOf(slot) + side)?.temperatureY ?: continue
                val step = abs(chart.slots[1].x - chart.slots[0].x)
                val line = slot.temperatureY!! + (next - slot.temperatureY) * numberWidth / 2 / step
                assertTrue(y < line - 1, "line through a number in $width x $height")
            }
            assertTrue(chart.labelBaseline - textSize >= chart.baseline, "label on a bar in $height, text $textSize")
            if (height >= 90) assertTrue((lines.maxOrNull() ?: 0f) + 2.5f <= (bars.minOrNull() ?: height), "bar on the line in $height")
            // Warmer is higher.
            val warm = chart.slots.filter { it.temperatureY != null }
            for ((a, b) in warm.zipWithNext()) {
                assertTrue((a.hour.temperature!! - b.hour.temperature!!) * (b.temperatureY!! - a.temperatureY!!) >= -1e-3)
                // A step of one degree is never more than a third of the space.
                assertTrue(abs(a.temperatureY - b.temperatureY) <= abs(a.hour.temperature - b.hour.temperature) / 3 * height)
            }
        }
    }

    @Test
    fun `texts below the hours never touch, and the important ones are always there`() = runBlocking<Unit> {
        val sizes = Arb.pair(Arb.numericFloat(5f, 60f), Arb.numericFloat(5f, 90f))
        checkAll(Arb.int(1..48), Arb.numericFloat(8f, 60f), sizes, Arb.int(0..47)) { count, step, (hour, date), midnight ->
            val width = 32 + step * (count - 1).coerceAtLeast(1)
            val chart = chartGeometry(hours(List(count) { 5.0 }, List(count) { 0 }), width, 109f, slotCount = count.coerceAtLeast(2))
            val widths = List(count) { if (it == midnight) date else hour }
            val starts = chart.labelStarts(widths, important = setOf(midnight), widest = hour, gap = 4f, overhang = 60f)
            assertEquals(count, starts.size)
            if (midnight < count) assertTrue(starts[midnight] != null, "no date")
            assertTrue(starts.any { it != null })
            val shown = starts.zip(widths).filter { it.first != null }.map { (start, width) -> start!! to start + width }
            for ((a, b) in shown.zipWithNext()) assertTrue(b.first - a.second >= 3.99f, "$a and $b touch, $hour in $step")
        }
    }

    @Test
    fun `there are as many times as fit, equally far apart`() {
        val chart = chartGeometry(design, 324f, 186f)
        fun shown(width: Float, important: Set<Int> = setOf(0)) =
            chart.labelStarts(List(8) { width }, important, widest = width, gap = 3f).withIndex().filter { it.value != null }.map { it.index }
        assertEquals((0..7).toList(), shown(36f))
        assertEquals(listOf(0, 2, 4, 6), shown(39f))
        assertEquals(listOf(0, 3, 6), shown(81f))
        // Inside of the chart, also at its ends.
        val starts = chart.labelStarts(List(8) { 36f }, setOf(0), widest = 36f, gap = 3f)
        assertEquals(0f, starts.first()!!, 0.01f)
        assertEquals(324f - 36f, starts.last()!!, 0.01f)
        assertEquals(chart.slots[3].x - 18, starts[3]!!, 0.01f)
    }

    @Test
    fun `a wide date takes the place of the hours beside it`() {
        val chart = chartGeometry(design, 324f, 186f)
        val widths = List(8) { if (it == 4) 60f else 30f }
        val starts = chart.labelStarts(widths, important = setOf(0, 4), widest = 30f, gap = 3f)
        assertEquals(listOf(0, 1, 2, 4, 6, 7), starts.withIndex().filter { it.value != null }.map { it.index })
    }

    @Test
    fun `only the highest bars have a number`() {
        fun highest(vararg probabilities: Int?) = highestBars(hours(List(probabilities.size) { 5.0 }, probabilities.toList()))
        assertEquals(setOf(2), highestBars(design))
        assertEquals(emptySet<Int>(), highest(0, 5, 19, 10))
        assertEquals(emptySet<Int>(), highest(null, null))
        assertEquals(setOf(0), highest(20))
        // One for each shower, but not two close together, and none on the way down.
        assertEquals(setOf(1, 8), highest(40, 90, 80, 30, 20, 50, 20, 30, 60, 50))
        assertEquals(setOf(0), highest(90, 80, 70, 60, 50, 40, 30, 20))
        // A long rain has a number on every screen.
        assertEquals(setOf(0, 6, 12), highest(*Array(14) { 90 }))
    }

    @Test
    fun `there is room for a number between the line and the highest bar`() = runBlocking<Unit> {
        val weather = Arb.list(Arb.pair(Arb.numericDouble(-60.0, 60.0), Arb.int(0..100)), 1..8)
        checkAll(weather, Arb.numericFloat(11f, 22f)) { values, textSize ->
            // As in the card of the next hours.
            val more = textSize - 11
            val chart = chartGeometry(
                hours(values.map { it.first }, values.map { it.second }), 400f, 199 + 3 * more, textSize = textSize, barText = 3 + more, moreLine = 90f,
            )
            val lowestPoint = chart.slots.maxOf { it.temperatureY!! } + ChartGeometry.DOT_RADIUS
            // Digits are at most three quarters as high as the font size.
            for (slot in chart.slots) assertTrue(chart.barTextBaseline(slot)!! - 0.75f * textSize > lowestPoint, "number on the line at $textSize")
            assertTrue(chart.labelBaseline - 0.75f * textSize > chart.baseline)
        }
    }
}
