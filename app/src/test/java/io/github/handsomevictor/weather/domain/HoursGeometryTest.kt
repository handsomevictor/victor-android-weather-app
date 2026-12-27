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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.math.abs

class HoursGeometryTest {
    private companion object {
        /** The widths of a percentage and of the drop before it. */
        const val CHANCE = 21f
        const val DROP = 7.5f
    }

    private val start = Instant.parse("2026-12-23T12:00:00Z")
    private fun hours(temperatures: List<Double?>, probabilities: List<Int?>) =
        temperatures.zip(probabilities).mapIndexed { i, (t, p) -> ChartHour(start.plusSeconds(i * 3_600L), t, p) }

    private fun geometry(hours: List<ChartHour>, width: Float = 324f, height: Float = 180f, textScale: Float = 1f, edge: Float = 14f) = hoursGeometry(
        hours, width, height, edge, textScale,
        numberWidths = hours.map { 16f * textScale }, chanceWidths = hours.map { CHANCE * textScale }, dropWidth = DROP * textScale,
    )

    private val showers = hours(listOf(9.0, 10.0, 10.0, 9.0, 8.0, 7.0, 6.0, 6.0), listOf(0, 5, 30, 70, 85, 60, 25, 10))

    @Tag("core")
    @Test
    fun `every hour is a column with its temperature, chance of rain, weather and time below each other`() {
        val hours = geometry(showers)
        assertEquals(8, hours.columns.size)
        assertEquals(14f, hours.columns.first())
        assertEquals(310f, hours.columns.last(), 0.01f)
        assertTrue(hours.points.all { it != null } && hours.numbers.all { it != null })
        // Warmer is higher, and the same is equally high.
        assertTrue(hours.points[1]!! < hours.points[0]!!)
        assertEquals(hours.points[1], hours.points[2])
        // Less than 20% is not worth a bar. But every hour has its number, on the bar or where it would begin.
        assertEquals(listOf(false, false, true, true, true, true, true, false), hours.bars.map { it != null })
        assertEquals(List(8) { true }, hours.chances.map { it != null })
        for ((bar, chance) in hours.bars.zip(hours.chances)) assertEquals(bar?.minus(3) ?: hours.barsBottom, chance!!.baseline)
        assertTrue(hours.barsBottom < hours.iconTop && hours.iconTop + hours.iconSize < hours.labels)
    }

    @Test
    fun `without a notable chance of rain there are no bars, and the line has more height`() {
        val dry = geometry(hours(List(8) { it.toDouble() }, List(8) { 19 }))
        assertTrue(dry.bars.all { it == null })
        assertEquals(List(8) { dry.barsBottom }, dry.chances.map { it?.baseline })
        assertTrue(dry.points.first()!! > geometry(showers).points.filterNotNull().max())
    }

    @Test
    fun `with little height the bars, the line and the percentages go away one after the other, but the numbers stay`() {
        fun parts(height: Float, hours: List<ChartHour> = showers) =
            geometry(hours, height = height + 0.1f).run { Triple(numbers.count { it != null }, chances.count { it != null }, curve.isNotEmpty() to bars.any { it != null }) }
        assertEquals(Triple(8, 0, false to false), parts(HoursGeometry.leastHeight(1f)))
        assertEquals(Triple(8, 8, false to false), parts(HoursGeometry.heightWithChances(1f)))
        assertEquals(Triple(8, 8, true to false), parts(HoursGeometry.heightWithLine(1f)))
        assertEquals(Triple(8, 8, true to true), parts(HoursGeometry.goodHeight(1f, isWet = true)))
        val dry = showers.map { it.copy(probability = 0) }
        assertEquals(Triple(8, 8, true to false), parts(HoursGeometry.goodHeight(1f, isWet = true), dry))
        assertEquals(1, geometry(showers, height = HoursGeometry.leastHeight(1f)).numbers.distinct().size)
    }

    /** One hour without its number was the mistake here: a bar alone does not say how likely the rain is. */
    @Test
    fun `where the hours are close to each other, the drops give way and not the numbers`() {
        fun drops(vararg chances: Int?, width: Float = 324f, edge: Float = 14f) =
            geometry(hours(List(chances.size) { 5.0 }, chances.toList()), width, edge = edge).chances.map { it?.run { drop != null } }
        // An hour that stays dry has no drop: a row of drops would look like rain.
        assertEquals(listOf(true, true, true, true, false, false), drops(100, 90, 20, 5, 0, 0))
        // Too close: only the first one says what the numbers are about. The same when all of them are dry.
        assertEquals(listOf(true, false, false, false, false, false, false, false), drops(100, 100, 90, 70, 50, 40, 30, 20, width = 230f, edge = 25f))
        // Not even room for that one, because the first hour is at the very end.
        assertEquals(List(8) { false }, drops(100, 100, 90, 70, 50, 40, 30, 20, width = 230f))
        assertEquals(listOf(true, false, false), drops(0, 0, 0))
        // Nobody knows anything about the first hour.
        assertEquals(listOf(null, true, false), drops(null, 0, 0))
        assertEquals(listOf(ChancePlace.Drop.Empty), geometry(hours(List(3) { 5.0 }, List(3) { 0 })).chances.mapNotNull { it?.drop })
    }

    /** How far the line goes up and down. */
    private fun HoursGeometry.lineHeight() = points.filterNotNull().run { max() - min() }

    @Test
    fun `a range of less than three degrees looks small`() {
        fun lineHeight(range: Double) = geometry(hours(List(8) { if (it % 2 == 0) 5.0 else 5.0 + range }, List(8) { 0 })).lineHeight()
        val high = lineHeight(12.0)
        assertTrue(high > 50, "$high")
        for (range in listOf(0.1, 1.0, 2.0, 2.9)) assertEquals(high * range.toFloat() / 4, lineHeight(range), 0.1f, "$range degrees")
        // From here on it is as high as it can be.
        for (range in listOf(4.0, 5.0, 40.0)) assertEquals(high, lineHeight(range), 0.1f, "$range degrees")
        // It is in the middle, also when the temperature stays the same.
        val middle = geometry(hours(listOf(0.0, 12.0), listOf(0, 0))).points.filterNotNull().average().toFloat()
        for (range in listOf(0.0, 1.0)) {
            assertEquals(middle, geometry(hours(listOf(5.0, 5.0 + range), listOf(0, 0))).points.filterNotNull().average().toFloat(), 0.1f, "$range degrees")
        }
    }

    @Test
    fun `below zero, warmer is higher too`() {
        val cold = listOf(-9.0, -10.0, -12.0, -3.0, 0.0, 1.0, -1.0, -20.0)
        val points = geometry(hours(cold, List(8) { 0 })).points.map { it!! }
        assertEquals(cold.indices.sortedByDescending { cold[it] }, cold.indices.sortedBy { points[it] })
        // Only the differences count.
        val warm = geometry(hours(cold.map { it + 40 }, List(8) { 0 })).points.map { it!! }
        for ((a, b) in points.zip(warm)) assertEquals(a, b, 0.01f)
    }

    @Test
    fun `when it stays dry, every hour says 0 and there are no bars`() {
        val dry = geometry(hours(listOf(9.0, 10.0, 10.0, 9.0, 8.0, 7.0, 6.0, 6.0), List(8) { 0 }))
        assertEquals(List(8) { null }, dry.bars)
        assertEquals(List(8) { dry.barsBottom }, dry.chances.map { it?.baseline })
        assertEquals(8, dry.numbers.count { it != null })
        // One empty drop says what the numbers are.
        assertEquals(listOf(ChancePlace.Drop.Empty), dry.chances.mapNotNull { it?.drop })
        // The line has the room of the bars.
        assertTrue(dry.lineHeight() > 1.3 * geometry(showers).lineHeight())
    }

    @Test
    fun `fewer than eight hours use the whole width, and nothing is made up for the others`() {
        for (count in 2..7) {
            val few = geometry(showers.take(count))
            assertEquals(listOf(count, count, count, count, count, count - 1), few.run { listOf(columns, points, numbers, bars, chances, curve) }.map { it.size }, "$count hours")
            assertEquals(14f to 310f, few.columns.first() to few.columns.last())
            for ((a, b) in few.columns.zipWithNext()) assertEquals(296f / (count - 1), b - a, 0.01f, "$count hours")
            assertTrue(few.points.all { it != null } && few.numbers.all { it != null } && few.chances.all { it != null })
        }
        assertEquals(listOf(162f), geometry(showers.take(1)).columns)
        assertTrue(geometry(emptyList()).run { columns.isEmpty() && points.isEmpty() && curve.isEmpty() && chances.isEmpty() })
    }

    @Test
    fun `an unknown temperature leaves a gap in the line`() {
        val gap = geometry(hours(listOf(5.0, 6.0, null, 7.0, 8.0, 8.0, 7.0, 6.0), List(8) { null }))
        assertEquals(1 + 4, gap.curve.size)
        assertEquals(null, gap.numbers[2])
        assertTrue(geometry(emptyList()).columns.isEmpty())
        assertEquals(listOf(162f), geometry(showers.take(1)).columns)
    }

    @Test
    fun `nothing touches, whatever the size and the weather`() = runBlocking<Unit> {
        val weather = Arb.list(Arb.pair(Arb.numericDouble(-60.0, 60.0).orNull(0.1), Arb.int(0..100).orNull(0.1)), 3..12)
        checkAll(weather, Arb.numericFloat(25f, 70f), Arb.numericFloat(0f, 300f), Arb.numericFloat(1f, 1.3f)) { values, step, more, scale ->
            val width = 28 + step * (values.size - 1)
            val height = HoursGeometry.leastHeight(scale) + more
            val hours = geometry(hours(values.map { it.first }, values.map { it.second }), width, height, scale)
            val name = "$width x $height at $scale: $values"
            fun digits(size: Float) = size * HoursGeometry.DIGITS
            val numbers = hours.numbers.filterNotNull()
            assertTrue(numbers.all { it - digits(hours.numberSize) >= -0.01f }, "above the edge, $name")
            // Below each other: the numbers, the line, the percentages, the bars, the icons, the times.
            val lowest = (hours.points.filterNotNull() + numbers).maxOrNull() ?: 0f
            hours.chances.filterNotNull().forEach { assertTrue(it.baseline - digits(hours.chanceSize) >= lowest + 2, "percentage on the line, $name") }
            hours.chances.filterNotNull().forEach { assertTrue(it.baseline < hours.iconTop - 3, "percentage on an icon, $name") }
            hours.bars.filterNotNull().forEach { assertTrue(it > lowest && it < hours.barsBottom, "bar on the line, $name") }
            assertTrue(lowest < hours.iconTop - 3 && hours.iconTop + hours.iconSize + 3 < hours.labels - digits(hours.labelSize) + 0.01f, name)
            assertTrue(hours.labels < height)
            // No number stands on the line.
            for (i in hours.columns.indices) {
                val number = hours.numbers[i] ?: continue
                for (part in hours.curve) for (x in listOf(-8f, -4f, 0f, 4f, 8f).map { hours.columns[i] + it * scale }) {
                    if (x in part.x1..part.x2) assertTrue(part.yAt(x) >= number + 3, "line through a number, $name")
                }
            }
            // All or none. The numbers and their drops do not touch, and stand below their own hour.
            val known = values.count { it.second != null }
            assertTrue(hours.chances.count { it != null } in setOf(0, known) && (height < HoursGeometry.heightWithChances(scale) || hours.chances.count { it != null } == known), name)
            fun ChancePlace.end() = start + (CHANCE + if (drop == null) 0f else DROP) * scale
            // Text as large as the largest needs wider hours, which the widget makes sure of.
            if (step >= CHANCE * scale + 4) for ((a, b) in hours.chances.filterNotNull().zipWithNext()) assertTrue(b.start - a.end() >= 3.9f, "percentages touch, $name")
            for ((x, chance) in hours.columns.zip(hours.chances)) if (chance != null) {
                assertTrue(chance.start >= 0 && chance.end() <= width + 0.01f, "outside, $name")
                assertTrue(abs(chance.end() - CHANCE * scale / 2 - x) <= DROP * scale, "beside its hour, $name")
            }
        }
    }

    /** A line that goes higher or lower than its points would show a temperature that nobody has forecast. */
    @Test
    fun `the line is smooth and stays between its points`() = runBlocking<Unit> {
        checkAll(Arb.list(Arb.numericFloat(0f, 200f), 2..12)) { ys ->
            val curve = smoothCurve(ys.indices.map { it * 40f }, ys)
            assertEquals(ys.size - 1, curve.size)
            for ((i, part) in curve.withIndex()) {
                assertEquals(ys[i], part.yAt(part.x1), 0.01f)
                assertEquals(ys[i + 1], part.yAt(part.x2), 0.01f)
                for (step in 0..20) assertTrue(part.yAt(part.x1 + 2 * step) in minOf(part.y1, part.y2) - 0.01f..maxOf(part.y1, part.y2) + 0.01f)
            }
            for ((a, b) in curve.zipWithNext()) assertTrue(abs((a.y2 - a.c2y) - (b.c1y - b.y1)) < 0.01f, "a corner in $ys")
        }
    }
}
