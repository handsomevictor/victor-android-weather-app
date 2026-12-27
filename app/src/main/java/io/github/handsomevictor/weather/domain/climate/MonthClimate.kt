package io.github.handsomevictor.weather.domain.climate

import kotlinx.serialization.Serializable
import java.time.Month
import java.time.Year
import kotlin.math.roundToInt

/** Eight of ten days lie between [low] and [high], and half of them below [median]. */
@Serializable
data class Spread(val low: Double, val median: Double, val high: Double)

/**
 * What one month is usually like at one place. "Days" are the mean number of such days in one month,
 * so they are not whole numbers. A value is null when there is not enough data for it.
 */
@Serializable
data class MonthClimate(
    /** From 1 to 12. */
    val month: Int,
    /** The years behind the numbers, in order. */
    val years: List<Int>,
    /** How many days this month usually has. */
    val length: Int,
    /** The highest temperature of each day. */
    val day: Spread? = null,
    /** The lowest temperature of each day. */
    val night: Spread? = null,
    val wetDays: Double? = null,
    /** In mm, for the whole month. */
    val precipitation: Double? = null,
    val snowfallDays: Double? = null,
    /** In cm. */
    val medianSnowDepth: Double? = null,
    val deepestSnow: Double? = null,
    val gustyDays: Double? = null,
    val stormyDays: Double? = null,
    /** On the first and on the last day of the month, in seconds. */
    val firstDaylight: Double? = null,
    val lastDaylight: Double? = null,
    /** Per day, in seconds. */
    val sunshine: Double? = null,
    val single: List<SingleMonth> = emptyList(),
) {
    val hasSnow: Boolean get() = (snowfallDays ?: 0.0) > 0 || (deepestSnow ?: 0.0) >= VISIBLE_SNOW_CM

    companion object {
        const val STRONG_GUST_KMH = 50.0
        const val STORM_GUST_KMH = 75.0

        /** The data has traces of snow that nobody would notice. */
        const val VISIBLE_SNOW_CM = 1.0
    }
}

/** The same month in one year. */
@Serializable
data class SingleMonth(val year: Int, val meanTemperature: Double?, val wetDays: Double?)

/** @param days all of them can be passed, in any order. Only the ones in [month] count. */
fun monthClimate(month: Month, days: List<DayClimate>): MonthClimate {
    // In order, because the sum of decimal numbers depends a little on it.
    val years = days.filter { it.date.month == month }.sortedBy { it.date }.groupBy { it.date.year }
    val all = years.values.flatten()
    val snow = all.mapNotNull { it.snowDepth }
    return MonthClimate(
        month = month.value,
        years = years.keys.toList(),
        length = years.keys.map { month.length(Year.isLeap(it.toLong())) }.meanOrNull()?.roundToInt() ?: month.minLength(),
        day = spreadOf(all.mapNotNull { it.maxTemperature }),
        night = spreadOf(all.mapNotNull { it.minTemperature }),
        wetDays = years.values.meanDays({ it.precipitation }) { it >= WET_DAY_MM },
        precipitation = years.values.mapNotNull { year -> year.total { it.precipitation } }.meanOrNull(),
        snowfallDays = years.values.meanDays({ it.snowfall }) { it > 0 },
        medianSnowDepth = snow.sorted().takeIf { it.isNotEmpty() }?.let { quantile(it, 0.5) },
        deepestSnow = snow.maxOrNull(),
        gustyDays = years.values.meanDays({ it.windGusts }) { it >= MonthClimate.STRONG_GUST_KMH },
        stormyDays = years.values.meanDays({ it.windGusts }) { it >= MonthClimate.STORM_GUST_KMH },
        firstDaylight = all.filter { it.date.dayOfMonth == 1 }.mapNotNull { it.daylight }.meanOrNull(),
        lastDaylight = all.filter { it.date.dayOfMonth == it.date.lengthOfMonth() }.mapNotNull { it.daylight }.meanOrNull(),
        sunshine = all.mapNotNull { it.sunshine }.meanOrNull(),
        single = years.map { (year, its) ->
            SingleMonth(
                year = year,
                meanTemperature = its.known { it.meanTemperature }?.meanOrNull(),
                wetDays = listOf(its).meanDays({ it.precipitation }) { it >= WET_DAY_MM },
            )
        },
    )
}

/** Null when there are no values. */
fun spreadOf(values: List<Double>): Spread? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    return Spread(quantile(sorted, 0.1), quantile(sorted, 0.5), quantile(sorted, 0.9))
}

/**
 * The value that has the given [part] of all values below it. Between two values it is on the straight
 * line from one to the other. NumPy, R and the spreadsheets do the same.
 *
 * @param part from 0 to 1.
 */
fun quantile(sorted: List<Double>, part: Double): Double {
    val position = part * (sorted.size - 1)
    val index = position.toInt().coerceAtMost(sorted.size - 1)
    val below = sorted[index]
    val above = sorted.getOrElse(index + 1) { below }
    // Rounding must never put a higher part below a lower one.
    return (below + (above - below) * (position - index)).coerceIn(below, above)
}

/** In how many days of one month [test] holds, as the mean of several years. */
private fun Collection<List<DayClimate>>.meanDays(value: (DayClimate) -> Double?, test: (Double) -> Boolean): Double? =
    mapNotNull { month -> month.total { day -> value(day)?.let { if (test(it)) 1.0 else 0.0 } } }.meanOrNull()

/** The sum for the whole month. Missing days count as if they were like the others. */
private fun List<DayClimate>.total(value: (DayClimate) -> Double?): Double? =
    known(value)?.let { it.sum() * (first().date.lengthOfMonth().toDouble() / it.size) }

/** The values that are there. Null when more than half of the month is missing, because the rest says too little. */
private fun List<DayClimate>.known(value: (DayClimate) -> Double?): List<Double>? =
    mapNotNull(value).takeIf { it.isNotEmpty() && it.size * 2 >= first().date.lengthOfMonth() }

internal fun Collection<Number>.meanOrNull(): Double? = if (isEmpty()) null else sumOf { it.toDouble() } / size
