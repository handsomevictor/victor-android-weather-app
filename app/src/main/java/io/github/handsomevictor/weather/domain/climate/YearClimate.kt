package io.github.handsomevictor.weather.domain.climate

import java.time.LocalDate
import java.time.Month
import java.time.Year

/** The whole year at one place, to compare it with other places. Values are for one mean year. */
data class YearClimate(
    val meanTemperature: Double?,
    /** Which month is the warmest, and the mean of its daily maximums. */
    val warmest: MonthValue?,
    /** Which month is the coldest, and the mean of its daily minimums. */
    val coldest: MonthValue?,
    /** In mm. */
    val precipitation: Double?,
    val wetDays: Double?,
    /** In seconds. */
    val sunshine: Double?,
    /** One value for each month, in mm. */
    val monthlyPrecipitation: List<Double?>,
    /** The mean temperature on each of the [DAYS_OF_YEAR], smoothed. Null where there is no data at all. */
    val curve: List<Double?>,
)

data class MonthValue(val month: Month, val value: Double)

/** The axis of every year has a February 29, so that the same date is at the same place in every year. */
const val DAYS_OF_YEAR = 366

/** Any leap year. */
private const val AXIS_YEAR = 2024

/** From 0 for January 1 to 365 for December 31. */
fun dayOfYear(date: LocalDate): Int = date.withYear(AXIS_YEAR).dayOfYear - 1

/** The other way round. The year of the result means nothing. */
fun dateOnAxis(day: Int): LocalDate = LocalDate.ofYearDay(AXIS_YEAR, day.coerceIn(0, DAYS_OF_YEAR - 1) + 1)

/** @param days of full years. @param months the statistics of the same days, from January to December. */
fun yearClimate(days: List<DayClimate>, months: List<MonthClimate>): YearClimate {
    val sorted = days.sortedBy { it.date }
    val byMonth = sorted.groupBy { it.date.month }
    val means = byMonth.mapNotNull { (month, its) -> its.mapNotNull { it.meanTemperature }.meanOrNull()?.let { MonthValue(month, it) } }
    fun monthlyMean(month: Month?, value: (DayClimate) -> Double?): MonthValue? =
        month?.let { byMonth.getValue(it).mapNotNull(value).meanOrNull()?.let { mean -> MonthValue(month, mean) } }
    return YearClimate(
        meanTemperature = sorted.mapNotNull { it.meanTemperature }.meanOrNull(),
        warmest = monthlyMean(means.maxByOrNull { it.value }?.month) { it.maxTemperature },
        coldest = monthlyMean(means.minByOrNull { it.value }?.month) { it.minTemperature },
        precipitation = months.map { it.precipitation }.sumOrNull(),
        wetDays = months.map { it.wetDays }.sumOrNull(),
        sunshine = sorted.yearlyTotal { it.sunshine },
        monthlyPrecipitation = months.map { it.precipitation },
        curve = temperatureCurve(sorted),
    )
}

/**
 * The mean of the same date in all years, then the mean of the seven days around it. December goes on into
 * January. In years without a February 29, the days next to it speak for it.
 */
fun temperatureCurve(days: List<DayClimate>): List<Double?> {
    val sums = DoubleArray(DAYS_OF_YEAR)
    val counts = IntArray(DAYS_OF_YEAR)
    for (day in days.sortedBy { it.date }) {
        val index = dayOfYear(day.date)
        sums[index] += day.meanTemperature ?: continue
        counts[index]++
    }
    val means = List(DAYS_OF_YEAR) { if (counts[it] == 0) null else sums[it] / counts[it] }
    return List(DAYS_OF_YEAR) { index ->
        (-SMOOTHING_SIDE..SMOOTHING_SIDE).mapNotNull { means[(index + it).mod(DAYS_OF_YEAR)] }.meanOrNull()
    }
}

private const val SMOOTHING_SIDE = 3

/** Missing days count as if they were like the others. */
private fun List<DayClimate>.yearlyTotal(value: (DayClimate) -> Double?): Double? = groupBy { it.date.year }.mapNotNull { (year, days) ->
    val known = days.mapNotNull(value)
    val length = Year.of(year).length()
    if (known.size * 2 < length) null else known.sum() * (length.toDouble() / known.size)
}.meanOrNull()

/** Null as soon as one is missing: the sum of eleven months is not a year. */
private fun List<Double?>.sumOrNull(): Double? = if (isEmpty() || any { it == null }) null else sumOf { it ?: 0.0 }
