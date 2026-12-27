package io.github.handsomevictor.weather.domain.climate

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.Place
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.arbitrary.orNull
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import kotlin.math.abs

class YearClimateTest {
    private fun climate(days: List<DayClimate>) = yearClimate(days, Month.entries.map { monthClimate(it, days) })

    @Test
    fun `finds the warmest and the coldest month in both halves of the world`() {
        for (isSouth in listOf(false, true)) {
            val year = climate(daysOf(2023, 2024, 2025, day = seasons(isSouth)))
            val (january, july) = Month.JANUARY to Month.JULY
            assertEquals(if (isSouth) january else july, year.warmest!!.month)
            assertEquals(if (isSouth) july else january, year.coldest!!.month)
            // The mean of the maximums is 4 degrees above the mean of the month, the one of the minimums 4 degrees below.
            assertEquals(28.9, year.warmest.value, 0.2)
            assertEquals(-8.9, year.coldest.value, 0.2)
            assertEquals(10.0, year.meanTemperature!!, 0.1)
        }
    }

    @Test
    fun `adds up the months of one mean year`() {
        // 2023 and 2025 have 1 mm on every day, the leap year has 3 mm on every day.
        val days = daysOf(2023, 2024, 2025) { DayClimate(it, precipitation = if (it.year == 2024) 3.0 else 1.0, sunshine = 7_200.0) }
        val year = climate(days)
        assertEquals((365 + 3 * 366 + 365) / 3.0, year.precipitation!!, 1e-6)
        assertEquals((365 + 366 + 365) / 3.0, year.wetDays!!, 1e-6)
        assertEquals((365 + 366 + 365) / 3.0 * 7_200, year.sunshine!!, 1e-3)
        assertEquals(12, year.monthlyPrecipitation.size)
        assertEquals((31 + 93 + 31) / 3.0, year.monthlyPrecipitation[0]!!, 1e-9)
        // Eleven months are not a year.
        assertNull(climate(days.filter { it.date.month != Month.MAY }).precipitation)
    }

    @Test
    fun `the curve is the mean of the same date and then of seven days`() {
        fun temperature(date: LocalDate) = when (date) {
            LocalDate.of(2023, 7, 10) -> 7.0
            LocalDate.of(2024, 7, 10) -> 14.0
            else -> 0.0
        }
        val curve = temperatureCurve(daysOf(2023, 2024, 2025) { DayClimate(it, meanTemperature = temperature(it)) })
        val middle = dayOfYear(LocalDate.of(2025, 7, 10))
        assertEquals(DAYS_OF_YEAR, curve.size)
        for (day in 0..<DAYS_OF_YEAR) assertEquals(if (abs(day - middle) <= 3) 1.0 else 0.0, curve[day]!!, 1e-9, "$day")
    }

    @Test
    fun `December goes on into January, and a February 29 without data has no gap`() {
        val days = daysOf(2023, 2025) { DayClimate(it, meanTemperature = if (it.monthValue == 12 && it.dayOfMonth == 31) 7.0 else 0.0) }
        val curve = temperatureCurve(days)
        assertEquals(1.0, curve[0]!!, 1e-9)
        assertEquals(1.0, curve[2]!!, 1e-9)
        assertEquals(0.0, curve[3]!!, 1e-9)
        assertEquals(0.0, curve[dayOfYear(LocalDate.of(2024, 2, 29))]!!, 1e-9)
        assertTrue(temperatureCurve(emptyList()).all { it == null })
    }

    @Test
    fun `the curve never leaves the range of the days, whatever their order is`() = runBlocking<Unit> {
        checkAll(Arb.list(Arb.numericDouble(-50.0, 50.0).orNull(0.05), 730..731), Arb.int()) { values, seed ->
            val days = values.mapIndexed { i, value -> DayClimate(LocalDate.of(2024, 1, 1).plusDays(i.toLong()), meanTemperature = value) }
            val curve = temperatureCurve(days)
            val known = values.filterNotNull()
            assertTrue(curve.filterNotNull().all { it >= known.min() - 1e-9 && it <= known.max() + 1e-9 })
            assertEquals(curve, temperatureCurve(days.shuffled(kotlin.random.Random(seed))))
        }
    }

    @Test
    fun `a date has the same place on the axis in every year`() {
        assertEquals(0, dayOfYear(LocalDate.of(2023, 1, 1)))
        assertEquals(59, dayOfYear(LocalDate.of(2024, 2, 29)))
        assertEquals(60, dayOfYear(LocalDate.of(2023, 3, 1)))
        assertEquals(60, dayOfYear(LocalDate.of(2024, 3, 1)))
        assertEquals(365, dayOfYear(LocalDate.of(2025, 12, 31)))
        for (day in 0..<DAYS_OF_YEAR) assertEquals(day, dayOfYear(dateOnAxis(day)))
    }

    @Test
    fun `the date is the one at the place`() {
        fun place(timezone: String) = Place(1, false, "", null, null, null, timezone, GridPoint.of(0.0, 0.0))
        val now = Instant.parse("2026-12-31T12:30:00Z")
        assertEquals(LocalDate.of(2027, 1, 1), place("Pacific/Auckland").today(now))
        assertEquals(LocalDate.of(2026, 12, 31), place("Pacific/Honolulu").today(now))
        assertEquals(LocalDate.of(2026, 12, 31), place("Not/AZone").today(now))
    }

    @Test
    fun `a year counts as full a few days after its end`() {
        assertEquals(listOf(2025, 2024, 2023), neededYears(LocalDate.of(2026, 12, 23)))
        assertEquals(listOf(2025, 2024, 2023), neededYears(LocalDate.of(2027, 1, 5)))
        assertEquals(listOf(2026, 2025, 2024), neededYears(LocalDate.of(2027, 1, 6)))
    }
}
