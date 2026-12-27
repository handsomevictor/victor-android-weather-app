package io.github.handsomevictor.weather.domain.climate

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.arbitrary.numericFloat
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.abs

class ClimateGeometryTest {
    private fun assertClose(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size, "$actual")
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 1e-6, "$actual") }
    }

    @Test
    fun `the lines of an axis are at round values`() {
        assertClose(listOf(-10.0, 0.0, 10.0, 20.0, 30.0), roundTicks(-12.3, 34.0, 5))
        assertClose(listOf(0.0, 20.0, 40.0, 60.0, 80.0), roundTicks(0.0, 86.0, 5))
        assertClose(listOf(0.0, 0.5, 1.0, 1.5), roundTicks(0.0, 1.6, 4))
        assertClose(listOf(22.0, 24.0, 26.0, 28.0, 30.0), roundTicks(21.0, 31.0, 5))
    }

    @Test
    fun `an axis has a few round lines, and all values are inside`() = runBlocking<Unit> {
        checkAll(Arb.list(Arb.numericDouble(-80.0, 130.0), 0..40), Arb.int(2, 7)) { values, most ->
            val axis = temperatureAxis(values, most)
            assertTrue(axis.ticks.size in 1..most, "$axis")
            assertTrue(axis.ticks.all { it >= axis.low - 1e-6 && it <= axis.high + 1e-6 }, "$axis")
            assertTrue(axis.high - axis.low >= 10)
            assertTrue(values.all { it > axis.low && it < axis.high }, "$axis $values")
            val rising = values.sorted().map(axis::part)
            assertEquals(rising.sorted(), rising)
        }
    }

    @Test
    fun `an axis for amounts starts at zero, also in a desert`() {
        val desert = amountAxis(listOf(0.0, 0.3), smallestTop = 20.0, mostTicks = 4)
        assertEquals(0.0, desert.low)
        assertEquals(20.0, desert.high)
        assertClose(listOf(0.0, 10.0, 20.0), desert.ticks)
        assertTrue(amountAxis(listOf(312.0), 20.0, 4).run { high > 312 && ticks.last() == 300.0 })
        assertClose(listOf(0.0, 10.0, 20.0), amountAxis(emptyList(), 20.0, 4).ticks)
    }

    @Test
    fun `every day has its place, and the finger finds it again`() = runBlocking<Unit> {
        checkAll(Arb.numericFloat(150f, 900f), Arb.int(0, DAYS_OF_YEAR - 1)) { width, day ->
            val plot = YearPlot(left = 30f, top = 10f, right = 30f + width, bottom = 190f, axis = AxisRange(-5.0, 25.0, emptyList()))
            assertEquals(day, plot.dayAt(plot.x(day)))
            assertTrue(plot.x(day) > plot.left && plot.x(day) < plot.right)
            // The line is never further from the finger than half a day.
            val finger = plot.left + width * 0.37f
            assertTrue(abs(plot.x(plot.dayAt(finger)) - finger) <= width / DAYS_OF_YEAR / 2 + 0.01f)
        }
    }

    @Test
    fun `a finger beside the chart means its first or last day`() {
        val plot = YearPlot(30f, 10f, 330f, 190f, AxisRange(0.0, 30.0, emptyList()))
        assertEquals(0, plot.dayAt(-50f))
        assertEquals(365, plot.dayAt(1_000f))
        assertEquals(190f, plot.y(0.0))
        assertEquals(10f, plot.y(30.0))
        assertEquals(100f, plot.y(15.0), 0.01f)
    }

    @Test
    fun `months start where their first day is`() {
        val plot = YearPlot(0f, 0f, 366f, 100f, AxisRange(0.0, 1.0, emptyList()))
        val starts = listOf(0f, 31f, 60f, 91f, 121f, 152f, 182f, 213f, 244f, 274f, 305f, 335f, 366f)
        for ((month, start) in starts.withIndex()) assertEquals(start, plot.monthStart(month), 0.01f)
        assertEquals(75.5f, plot.monthMiddle(2), 0.01f)
        assertEquals(dayOfYear(LocalDate.of(2025, 3, 1)), plot.dayAt(plot.monthStart(2) + 0.1f))
    }

    @Test
    fun `bars stand side by side inside of their month`() = runBlocking<Unit> {
        checkAll(Arb.numericFloat(180f, 900f), Arb.int(1, 3), Arb.int(0, 11)) { width, count, month ->
            val plot = barPlot(40f, 0f, 40f + width, 120f, amountAxis(listOf(100.0), 20.0, 4), count)
            assertTrue(plot.barWidth >= 2.5f, "$plot")
            val left = plot.left + month * plot.monthWidth
            assertTrue(plot.barLeft(month, 0) > left)
            assertTrue(plot.barLeft(month, count - 1) + plot.barWidth < left + plot.monthWidth)
            for (place in 1..<count) assertTrue(plot.barLeft(month, place) >= plot.barLeft(month, place - 1) + plot.barWidth + 1)
            assertEquals(month, plot.monthAt(plot.monthMiddle(month)))
        }
    }

    @Test
    fun `a little rain can be seen and none cannot`() {
        val plot = barPlot(0f, 0f, 360f, 100f, AxisRange(0.0, 200.0, emptyList()), 1)
        assertEquals(0f, plot.barHeight(0.0))
        assertEquals(1f, plot.barHeight(0.1))
        assertEquals(50f, plot.barHeight(100.0))
        assertEquals(0, plot.monthAt(-20f))
        assertEquals(11, plot.monthAt(400f))
    }

    @Test
    fun `the days of a month fill the row without touching`() = runBlocking<Unit> {
        checkAll(Arb.numericFloat(150f, 900f), Arb.int(28, 31), Arb.numericDouble(0.0, 300.0)) { width, days, rain ->
            val grid = DayGrid(left = 40f, right = 40f + width, days = days)
            assertEquals(40f, grid.x(1), 0.01f)
            assertEquals(grid.right, grid.x(days) + grid.cellWidth, 0.05f)
            assertTrue(grid.cellWidth > 2 && grid.x(2) - grid.x(1) - grid.cellWidth >= 0.99f)
            val radius = grid.dotRadius(rain)
            assertEquals(rain < WET_DAY_MM, radius == null)
            if (radius != null) assertTrue(radius >= 1f && radius <= grid.cellWidth / 2, "$radius in ${grid.cellWidth}")
            assertTrue((grid.dotRadius(rain + 5) ?: 0f) >= (radius ?: 0f))
        }
        assertNull(DayGrid(0f, 300f, 31).dotRadius(null))
    }
}
