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

    private fun ChartGeometry.line() = slots.map { it.temperatureY!! }

    @Tag("core")
    @Test
    fun `the line fills its room, and the highest bar would fill the one of the bars`() {
        val chart = chartGeometry(hours(listOf(4.0, 12.0, 8.0), listOf(100, 50, 0)), step = 44f)
        assertEquals(listOf(chart.lineBottom, chart.lineTop, (chart.lineTop + chart.lineBottom) / 2), chart.line())
        assertEquals(78f, chart.lineBottom - chart.lineTop)
        assertEquals(listOf(40f, 20f, 2f), chart.slots.map { chart.baseline - it.barTop!! })
        assertEquals(listOf(16f, 60f, 104f), chart.slots.map { it.x })
        assertEquals(120f, chart.width)
    }

    /** The owner wants them close together. */
    @Test
    fun `less than 40 dp are between the line and the highest possible bar`() {
        val chart = chartGeometry(design, step = 44f)
        assertTrue(chart.baseline - 40 - chart.lineBottom in 20f..40f, "${chart.baseline - 40 - chart.lineBottom}")
    }

    @Test
    fun `a range of less than four degrees is drawn as four degrees, in the middle`() {
        assertEquals(TemperatureScale(12.5f, 8.5f), temperatureScale(hours(listOf(10.0, 11.0), listOf(0, 0))))
        assertEquals(TemperatureScale(12f, 8f), temperatureScale(hours(List(8) { 10.0 }, List(8) { 0 })))
        assertEquals(TemperatureScale(2f, -12f), temperatureScale(hours(listOf(-12.0, null, 2.0), listOf(0, 0, 0))))
        assertEquals(TemperatureScale(2f, -2f), temperatureScale(emptyList()))
    }

    @Test
    fun `the first hours decide about the scale, and another one never brings the line onto the bars`() {
        val hours = hours(List(9) { 10.0 + it } + List(12) { 40.0 } + List(12) { -40.0 }, List(33) { 100 })
        val chart = chartGeometry(hours, step = 44f)
        assertEquals(chart.lineBottom, chart.line().first())
        assertEquals(chart.lineTop, chart.line()[8])
        assertTrue(chart.line().all { it in chart.lineTop..chart.lineBottom })
        val later = chart.on(temperatureScale(hours.takeLast(20)))
        assertEquals(chart.lineTop, later.line()[20])
        assertEquals(chart.lineBottom, later.line().last())
        assertEquals(chart.slots.map { it.barTop }, later.slots.map { it.barTop }, "only the line moves")
    }

    @Test
    fun `no probability at all still shows short bars, and unknown values are left out`() {
        assertTrue(chartGeometry(hours(List(8) { 5.0 }, List(8) { 0 }), 44f).run { slots.all { it.barTop == baseline - 2f } })
        val chart = chartGeometry(hours(listOf(6.0, null, 7.0), listOf(null, 50, 60)), 44f)
        assertNull(chart.slots[1].temperatureY)
        assertNull(chart.slots[0].barTop)
        assertEquals(emptyList<ChartSlot>(), chartGeometry(emptyList(), 44f).slots)
    }

    @Test
    fun `everything has its room, whatever the size and the weather`() = runBlocking<Unit> {
        val weather = Arb.list(Arb.pair(Arb.numericDouble(-60.0, 60.0).orNull(0.1), Arb.int(0..100).orNull(0.1)), 1..48)
        checkAll(weather, Arb.numericFloat(38f, 90f), Arb.numericFloat(11f, 24f), Arb.int(0..47)) { values, step, textSize, first ->
            val hours = hours(values.map { it.first }, values.map { it.second })
            val nameHeight = textSize * 1.45f
            val chart = chartGeometry(hours, step, textSize, nameHeight).on(temperatureScale(hours.drop(first).take(9)))
            // Digits are at most three quarters as high as the font size.
            val digits = 0.75f * textSize
            val numberWidth = min(2.6f * textSize, step - 5)
            for ((index, slot) in chart.slots.withIndex()) {
                assertTrue(slot.x in 15.99f..chart.width - 15.99f)
                slot.barTop?.let {
                    assertTrue(chart.barTextBaseline(slot)!! - digits >= chart.nameTop + nameHeight, "number on the name at $textSize")
                    assertTrue(it < chart.baseline)
                }
                val y = slot.temperatureY ?: continue
                assertTrue(y + ChartGeometry.DOT_RADIUS < chart.nameTop, "the line on the name")
                val number = chart.numberBaseline(index, numberWidth)!!
                assertTrue(number - digits >= 0, "number above the edge")
                // The line passes below both lower corners of every number.
                for (side in listOf(-1, 1)) {
                    val next = chart.slots.getOrNull(index + side)?.temperatureY ?: continue
                    assertTrue(number < y + (next - y) * numberWidth / 2 / step - 1, "line through a number")
                }
            }
            assertTrue(chart.labelBaseline - digits > chart.baseline && chart.labelBaseline < chart.height, "label on a bar at $textSize")
            // Warmer is never lower.
            val warm = chart.slots.filter { it.temperatureY != null }
            for ((a, b) in warm.zipWithNext()) assertTrue((a.hour.temperature!! - b.hour.temperature!!) * (b.temperatureY!! - a.temperatureY!!) >= -1e-3)
        }
    }

    @Test
    fun `texts below the hours never touch, and the important ones are always there`() = runBlocking<Unit> {
        val sizes = Arb.pair(Arb.numericFloat(5f, 60f), Arb.numericFloat(5f, 90f))
        checkAll(Arb.int(1..48), Arb.numericFloat(8f, 60f), sizes, Arb.int(0..47)) { count, step, (hour, date), midnight ->
            val chart = chartGeometry(hours(List(count) { 5.0 }, List(count) { 0 }), step)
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
        val chart = chartGeometry(design, step = 292 / 7f)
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
        val chart = chartGeometry(design, step = 292 / 7f)
        val widths = List(8) { if (it == 4) 60f else 30f }
        val starts = chart.labelStarts(widths, important = setOf(0, 4), widest = 30f, gap = 3f)
        assertEquals(listOf(0, 1, 2, 4, 6, 7), starts.withIndex().filter { it.value != null }.map { it.index })
    }

    @Test
    fun `a bar has a number from ten percent on`() {
        assertEquals(listOf(false, false, false, true, true), hours(List(5) { 5.0 }, listOf(null, 0, 9, 10, 100)).map { it.hasNumber })
    }
}
