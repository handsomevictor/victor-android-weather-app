package io.github.handsomevictor.weather.domain.climate

import io.github.handsomevictor.weather.domain.Place
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** Everything that the pages show about one place, made from its saved days. */
data class PlaceClimate(
    /** The full years behind the statistics, in order. */
    val years: List<Int>,
    /** From January to December. */
    val months: List<MonthClimate>,
    val year: YearClimate,
    /** The days of the full years and of [unfinished], by month. */
    val days: Map<YearMonth, List<DayClimate>>,
    /** The year that is not over yet. It is not part of the statistics. Null when nothing of it is saved. */
    val unfinished: UnfinishedYear?,
)

data class UnfinishedYear(val year: Int, val lastDay: LocalDate)

/** Which years had the lowest and the highest value. Several years when they are equal. */
data class Extremes(val lowest: Double, val lowestYears: List<Int>, val highest: Double, val highestYears: List<Int>) {
    val areEqual: Boolean get() = lowest == highest
}

/**
 * @param values by year.
 * @param step values that look the same on the screen are the same: 0.1 for a temperature with one decimal.
 */
fun extremes(values: Map<Int, Double?>, step: Double): Extremes? {
    val shown = values.mapNotNull { (year, value) -> value?.let { year to (it / step).roundToInt() * step } }
    if (shown.isEmpty()) return null
    val lowest = shown.minOf { it.second }
    val highest = shown.maxOf { it.second }
    return Extremes(
        lowest, shown.filter { it.second == lowest }.map { it.first }.sorted(),
        highest, shown.filter { it.second == highest }.map { it.first }.sorted(),
    )
}

/** The date at the place. The phone can be in another day. */
fun Place.today(now: Instant): LocalDate = now.atZone(
    try {
        ZoneId.of(timezone)
    } catch (_: DateTimeException) {
        // This phone does not know the zone yet.
        ZoneOffset.UTC
    },
).toLocalDate()

/** A year is over a few days later than on the calendar, because its last days are not final before. */
fun lastFullYear(today: LocalDate): Int = today.minusDays(SETTLING_DAYS).year - 1

/** The years that the statistics need, the newest first. */
fun neededYears(today: LocalDate): List<Int> = lastFullYear(today).let { last -> List(CLIMATE_YEARS) { last - it } }

private const val SETTLING_DAYS = 5L
