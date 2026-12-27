package io.github.handsomevictor.weather.domain.climate

import java.time.Month
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** The values that an axis covers, and the round ones among them that get a line. */
data class AxisRange(val low: Double, val high: Double, val ticks: List<Double>) {
    /** Where a value is, from 0 at [low] to 1 at [high]. */
    fun part(value: Double): Float = ((value - low) / (high - low)).toFloat().coerceIn(0f, 1f)
}

/**
 * An axis for temperatures. A small range is widened, so that one degree never looks like a different climate.
 *
 * @param values in the unit in which they are shown, so that the ticks are round in it.
 */
fun temperatureAxis(values: Collection<Double>, mostTicks: Int): AxisRange {
    val lowest = values.minOrNull() ?: 0.0
    val highest = values.maxOrNull() ?: 0.0
    val more = max(0.0, SMALLEST_RANGE - (highest - lowest)) / 2
    // Room for the line itself and for the numbers beside it.
    val margin = (highest - lowest + 2 * more) * 0.04
    return axis(lowest - more - margin, highest + more + margin, mostTicks)
}

/** An axis from 0 on. In a desert the bars stay small. */
fun amountAxis(values: Collection<Double>, smallestTop: Double, mostTicks: Int): AxisRange =
    axis(0.0, max(smallestTop, (values.maxOrNull() ?: 0.0) * 1.04), mostTicks)

private fun axis(low: Double, high: Double, mostTicks: Int) = AxisRange(low, high, roundTicks(low, high, mostTicks))

/** Multiples of 1, 2 or 5 and their tenfolds between [from] and [to], not more than [most]. */
fun roundTicks(from: Double, to: Double, most: Int): List<Double> {
    require(to > from && most > 0) { "No axis from $from to $to" }
    var power = 10.0.pow(floor(log10((to - from) / most)))
    while (true) {
        for (factor in listOf(1, 2, 5)) {
            val step = factor * power
            val first = ceil(from / step - ROUNDING).toLong()
            val last = floor(to / step + ROUNDING).toLong()
            if (last - first < most) return (first..last).map { it * step }
        }
        power *= 10
    }
}

/** A chart of a whole year in dp, from the top left. January is on the left. */
data class YearPlot(val left: Float, val top: Float, val right: Float, val bottom: Float, val axis: AxisRange) {
    val width: Float get() = right - left

    /** The middle of a day, see [dayOfYear]. */
    fun x(day: Int): Float = left + (day + 0.5f) / DAYS_OF_YEAR * width

    fun y(value: Double): Float = bottom - axis.part(value) * (bottom - top)

    /** Which day is at [x]. Beside the chart it is the first or the last one. */
    fun dayAt(x: Float): Int = floor((x - left) / width * DAYS_OF_YEAR).toInt().coerceIn(0, DAYS_OF_YEAR - 1)

    /** Where a month starts, from 0 for January. 12 is the end of the year. All months are as wide as they are long. */
    fun monthStart(month: Int): Float = left + MONTH_STARTS[month].toFloat() / DAYS_OF_YEAR * width

    fun monthMiddle(month: Int): Float = (monthStart(month) + monthStart(month + 1)) / 2
}

/** From 0 for January. @param day see [dayOfYear]. */
fun monthOfDay(day: Int): Int = dateOnAxis(day).monthValue - 1

private val MONTH_STARTS = Month.entries.map { it.firstDayOfYear(true) - 1 } + DAYS_OF_YEAR

/** The bars of a year in dp: one group for each month, with one bar for each place. */
data class BarPlot(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val axis: AxisRange,
    /** How many places. */
    val count: Int,
    val barWidth: Float,
) {
    val monthWidth: Float get() = (right - left) / MONTHS

    /** From 0 for January. */
    fun monthMiddle(month: Int): Float = left + (month + 0.5f) * monthWidth

    fun barLeft(month: Int, place: Int): Float =
        monthMiddle(month) - (count * barWidth + (count - 1) * BAR_GAP) / 2 + place * (barWidth + BAR_GAP)

    /** A little rain has at least a flat bar, none has none. */
    fun barHeight(value: Double): Float = if (value <= 0) 0f else max(1f, axis.part(value) * (bottom - top))

    fun monthAt(x: Float): Int = floor((x - left) / monthWidth).toInt().coerceIn(0, MONTHS - 1)

    companion object {
        const val BAR_GAP = 1.5f
    }
}

/** The bars get as wide as there is room, with some space between the months. */
fun barPlot(left: Float, top: Float, right: Float, bottom: Float, axis: AxisRange, count: Int): BarPlot {
    val room = (right - left) / MONTHS * 0.76f
    val width = min(WIDEST_BAR, (room - (count - 1) * BarPlot.BAR_GAP) / count)
    return BarPlot(left, top, right, bottom, axis, count, width)
}

/** The days of one month side by side in dp, for one year above the other. */
data class DayGrid(val left: Float, val right: Float, val days: Int) {
    private val step: Float get() = (right - left + gap) / days
    val gap: Float get() = if (right - left > 9 * days) 2f else 1f
    val cellWidth: Float get() = step - gap

    /** @param day from 1. */
    fun x(day: Int): Float = left + (day - 1) * step

    fun middle(day: Int): Float = x(day) + cellWidth / 2

    /** The area of a dot is as large as the rain of its day, up to a limit. Null for a dry day. */
    fun dotRadius(precipitation: Double?): Float? = when {
        precipitation == null || precipitation < WET_DAY_MM -> null
        else -> (sqrt(precipitation / HEAVY_RAIN_MM).toFloat() * largestDot).coerceIn(min(1.25f, largestDot), largestDot)
    }

    private val largestDot: Float get() = min(3.5f, cellWidth / 2)

    private companion object {
        const val HEAVY_RAIN_MM = 20.0
    }
}

const val MONTHS = 12
private const val SMALLEST_RANGE = 10.0
private const val WIDEST_BAR = 14f
private const val ROUNDING = 1e-6
