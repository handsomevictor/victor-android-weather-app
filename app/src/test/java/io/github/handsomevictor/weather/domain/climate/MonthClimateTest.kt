package io.github.handsomevictor.weather.domain.climate

import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.Month
import kotlin.random.Random

class MonthClimateTest {
    private fun assertSpread(low: Double, median: Double, high: Double, values: List<Double>) {
        val spread = spreadOf(values)!!
        assertEquals(low, spread.low, 1e-9)
        assertEquals(median, spread.median, 1e-9)
        assertEquals(high, spread.high, 1e-9)
    }

    /** The expected values come from numpy.quantile. */
    @Tag("core")
    @Test
    fun `a quantile lies on the line between two values`() {
        assertSpread(1.9, 5.5, 9.1, (1..10).map { it.toDouble() }.shuffled(Random(1)))
        assertSpread(-2.8, 1.0, 4.4, listOf(1.0, -4.0, 5.0, 1.0, 4.0, 2.0, -2.0))
        assertSpread(7.0, 7.0, 7.0, listOf(7.0))
        assertNull(spreadOf(emptyList()))
    }

    @Tag("core")
    @Test
    fun `P10, median and P90 are in this order, whatever the order of the days is`() = runBlocking<Unit> {
        checkAll(Arb.list(Arb.numericDouble(-60.0, 60.0), 1..200), Arb.long()) { values, seed ->
            val spread = spreadOf(values)!!
            val inOrder = listOf(values.min(), spread.low, spread.median, spread.high, values.max())
            assertTrue(inOrder.zipWithNext().all { (a, b) -> a <= b }, "$inOrder")
            assertEquals(spread, spreadOf(values.shuffled(Random(seed))))
        }
    }

    /** Every value can be missing. */
    private val anyDay = arbitrary { source ->
        val random = source.random
        fun value(from: Double, to: Double) = random.nextDouble(from, to).takeIf { random.nextInt(10) > 0 }
        val low = random.nextDouble(-60.0, 40.0)
        DayClimate(
            date = LocalDate.of(2023, 1, 1).plusDays(random.nextLong(1_096)),
            maxTemperature = value(low, low + 20), minTemperature = low, meanTemperature = value(low, low + 20),
            precipitation = value(0.0, 60.0), snowfall = value(0.0, 30.0), snowDepth = value(0.0, 200.0),
            windGusts = value(0.0, 150.0), sunshine = value(0.0, 60_000.0), daylight = value(0.0, 86_400.0),
        )
    }

    @Test
    fun `no statistic depends on the order of the days, and all of them are possible`() = runBlocking<Unit> {
        checkAll(Arb.list(anyDay, 0..200), Arb.long(), Arb.int(1, 12)) { some, seed, number ->
            val days = some.distinctBy { it.date }
            val month = Month.of(number)
            val climate = monthClimate(month, days)
            assertEquals(climate, monthClimate(month, days.shuffled(Random(seed))))
            for (spread in listOfNotNull(climate.day, climate.night)) {
                assertTrue(spread.low <= spread.median && spread.median <= spread.high)
            }
            for (count in listOfNotNull(climate.wetDays, climate.snowfallDays, climate.gustyDays, climate.stormyDays)) {
                assertTrue(count >= 0 && count <= climate.length + 1, "$climate")
            }
            assertTrue((climate.stormyDays ?: 0.0) <= (climate.gustyDays ?: 0.0) + 1e-9)
            assertTrue((climate.medianSnowDepth ?: 0.0) <= (climate.deepestSnow ?: 0.0))
            assertEquals(days.filter { it.date.month == month }.map { it.date.year }.distinct().sorted(), climate.years)
        }
    }

    @Test
    fun `counts days as the mean of the years`() {
        val rainyDays = mapOf(2023 to 10, 2024 to 14, 2025 to 9)
        val climate = monthClimate(
            Month.MARCH,
            daysOf(Month.MARCH, 2023, 2024, 2025) { date ->
                val day = date.dayOfMonth
                DayClimate(
                    date,
                    // 0.9 mm is not a day with rain, 1.0 mm is one.
                    precipitation = if (day <= rainyDays.getValue(date.year)) 1.0 else 0.9,
                    snowfall = if (day <= 3) 0.1 else 0.0,
                    snowDepth = if (day <= 20) day.toDouble() else 0.0,
                    windGusts = if (day == 1) 75.0 else if (day <= 4) 50.0 else 49.9,
                    sunshine = if (day % 2 == 0) 7_200.0 else 3_600.0,
                    daylight = 36_000.0 + day * 60,
                )
            },
        )
        assertEquals(listOf(2023, 2024, 2025), climate.years)
        assertEquals(31, climate.length)
        assertEquals(11.0, climate.wetDays!!, 1e-9)
        assertEquals(11.0 + 0.9 * 20, climate.precipitation!!, 1e-9)
        assertEquals(3.0, climate.snowfallDays!!, 1e-9)
        assertEquals(5.0, climate.medianSnowDepth)
        assertEquals(20.0, climate.deepestSnow)
        assertEquals(4.0, climate.gustyDays!!, 1e-9)
        assertEquals(1.0, climate.stormyDays!!, 1e-9)
        assertEquals(36_060.0, climate.firstDaylight)
        assertEquals(37_860.0, climate.lastDaylight)
        assertEquals((15 * 7_200.0 + 16 * 3_600) / 31, climate.sunshine!!, 1e-9)
        assertEquals(listOf(10.0, 14.0, 9.0), climate.single.map { it.wetDays!! })
        assertTrue(climate.hasSnow)
    }

    @Test
    fun `February ends on another day in a leap year`() {
        val climate = monthClimate(
            Month.FEBRUARY,
            daysOf(Month.FEBRUARY, 2023, 2024, 2025) { DayClimate(it, precipitation = 2.0, daylight = it.dayOfMonth * 100.0) },
        )
        assertEquals(28, climate.length)
        assertEquals((28 + 29 + 28) / 3.0, climate.wetDays!!, 1e-9)
        assertEquals(100.0, climate.firstDaylight)
        assertEquals((2_800 + 2_900 + 2_800) / 3.0, climate.lastDaylight!!, 1e-9)
    }

    @Test
    fun `missing days count like the others, and a month with too many of them does not count`() {
        val days = daysOf(Month.JUNE, 2023, 2024, 2025) {
            DayClimate(it, precipitation = if (it.dayOfMonth <= 10) 6.0 else 0.0, meanTemperature = 20.0)
        }
        // Every second day of 2024 is missing: 5 of 15 days are wet, so 10 of 30.
        val gaps = days.map { if (it.date.year == 2024 && it.date.dayOfMonth % 2 == 0) it.copy(precipitation = null) else it }
        assertEquals(10.0, monthClimate(Month.JUNE, gaps).wetDays!!, 1e-9)
        assertEquals(60.0, monthClimate(Month.JUNE, gaps).precipitation!!, 1e-9)
        // Only the first ten days of 2024 are there. They would say that it rains every day.
        val few = days.map { if (it.date.year == 2024 && it.date.dayOfMonth > 10) DayClimate(it.date) else it }
        val climate = monthClimate(Month.JUNE, few)
        assertEquals(10.0, climate.wetDays!!, 1e-9)
        assertEquals(listOf(10.0, null, 10.0), climate.single.map { it.wetDays })
        assertEquals(listOf(20.0, null, 20.0), climate.single.map { it.meanTemperature })
    }

    @Test
    fun `without days there is nothing, and it is not an error`() {
        val climate = monthClimate(Month.MAY, emptyList())
        assertEquals(MonthClimate(month = 5, years = emptyList(), length = 31), climate)
        assertFalse(climate.hasSnow)
    }

    @Test
    fun `polar night has no daylight and polar day has 24 hours`() {
        fun daylight(month: Int) = if (month in 5..7) 86_400.0 else if (month in 3..9) 40_000.0 else 0.0
        val days = daysOf(2023, 2024, 2025) { DayClimate(it, daylight = daylight(it.monthValue)) }
        assertEquals(listOf(0.0, 0.0), monthClimate(Month.DECEMBER, days).run { listOf(firstDaylight, lastDaylight) })
        assertEquals(listOf(86_400.0, 86_400.0), monthClimate(Month.JUNE, days).run { listOf(firstDaylight, lastDaylight) })
    }

    @Test
    fun `snow that nobody would notice is no snow`() {
        fun climate(snowfall: Double, depth: Double) =
            monthClimate(Month.MAY, daysOf(Month.MAY, 2025) { DayClimate(it, snowfall = snowfall, snowDepth = depth) })
        assertFalse(climate(0.0, 0.0).hasSnow)
        assertFalse(climate(0.0, 0.4).hasSnow)
        assertTrue(climate(0.0, 1.0).hasSnow)
        assertTrue(climate(0.07, 0.0).hasSnow)
    }

    @Test
    fun `the cache gives back the same numbers`() = runBlocking<Unit> {
        checkAll(Arb.list(anyDay, 0..200)) { days ->
            val climate = monthClimate(Month.JANUARY, days.distinctBy { it.date })
            assertEquals(climate, Json.decodeFromString<MonthClimate>(Json.encodeToString(climate)))
        }
    }

    @Test
    fun `years that look the same are the same`() {
        val found = extremes(mapOf(2023 to 7.61, 2024 to 7.8, 2025 to 7.96), step = 0.1)!!
        assertEquals(Extremes(7.6, listOf(2023), 8.0, listOf(2025)), found.rounded())
        val same = extremes(mapOf(2023 to 7.96, 2024 to 8.04, 2025 to null), 0.1)!!
        assertTrue(same.areEqual)
        assertEquals(listOf(2023, 2024), same.lowestYears)
        assertEquals(listOf(2023, 2025), extremes(mapOf(2025 to 9.0, 2024 to 12.0, 2023 to 9.2), 1.0)!!.lowestYears)
        assertNull(extremes(mapOf(2023 to null), 1.0))
    }

    private fun Extremes.rounded() = copy(lowest = Math.round(lowest * 10) / 10.0, highest = Math.round(highest * 10) / 10.0)
}
