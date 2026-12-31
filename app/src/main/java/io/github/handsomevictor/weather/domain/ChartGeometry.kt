package io.github.handsomevictor.weather.domain

import java.time.Instant
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * One hour of the chart: the temperature at [time], and the probability of rain in the hour after it.
 *
 * @param canSnow what falls then does not have to be rain.
 */
data class ChartHour(val time: Instant, val temperature: Double?, val probability: Int?, val canSnow: Boolean = false)

/** Where one hour is drawn. */
data class ChartSlot(
    val hour: ChartHour,
    val x: Float,
    /** Null when the temperature is not known. The line has a gap there. */
    val temperatureY: Float?,
    /** The bar goes from here down to [ChartGeometry.baseline]. Null when the probability is not known. */
    val barTop: Float?,
)

/** The whole chart in dp, from the top left. The widgets have their own, see [HoursGeometry]. */
data class ChartGeometry(
    val width: Float,
    val height: Float,
    val slots: List<ChartSlot>,
    val baseline: Float,
    val textSize: Float,
    val barWidth: Float,
) {
    val labelBaseline: Float get() = height - if (height >= TALL) 6f else 4f

    /**
     * The number stands above its dot. When the line comes from high above, it would cross the number, so
     * the number moves up until the line passes below its corners.
     *
     * @param width of the number.
     */
    fun numberBaseline(slot: ChartSlot, width: Float): Float? {
        val y = slot.temperatureY ?: return null
        val index = slots.indexOf(slot)
        val steepest = listOf(index - 1, index + 1).maxOf { neighbour ->
            slots.getOrNull(neighbour)?.let { other -> other.temperatureY?.let { (y - it) / abs(other.x - slot.x) } } ?: 0f
        }
        val halfLine = LINE_WIDTH / 2 * hypot(1f, steepest)
        return y - max(NUMBER_ABOVE_DOT, steepest * width / 2 + halfLine + 1)
    }

    /** Above the bar, in the room that [chartGeometry] has left there. Null when the probability is not known. */
    fun barTextBaseline(slot: ChartSlot): Float? = slot.barTop?.let { it - TEXT_ABOVE_BAR }

    /**
     * Where the texts below the hours begin. Null for a text without room: neighbours never touch each other.
     *
     * @param widths of the texts.
     * @param important these are always there, and the others make room for them. The rest is equally far apart: every hour, or
     * every second one, and so on.
     * @param widest of the texts that are not important, on any day. So the number of texts does not depend on the time of the day.
     * @param overhang how far a text may stand out at both ends of the chart.
     */
    fun labelStarts(widths: List<Float>, important: Set<Int>, widest: Float, gap: Float, overhang: Float = 0f): List<Float?> {
        val step = if (slots.size < 2) width else slots[1].x - slots[0].x
        val every = (1..slots.size).firstOrNull { it * step >= widest + gap } ?: slots.size.coerceAtLeast(1)
        val starts = slots.zip(widths) { slot, width -> (slot.x - width / 2).coerceAtMost(this.width + overhang - width).coerceAtLeast(-overhang) }
        val shown = mutableListOf<Int>()
        for (index in important.sorted() + slots.indices.filter { it !in important && it % every == 0 }) {
            val start = starts.getOrNull(index) ?: continue
            if (shown.all { start >= starts[it] + widths[it] + gap || start + widths[index] + gap <= starts[it] }) shown += index
        }
        return starts.mapIndexed { index, start -> start.takeIf { index in shown } }
    }

    companion object {
        const val LINE_WIDTH = 2f
        const val DOT_RADIUS = 2.5f
        const val BAR_RADIUS = 2f
        private const val NUMBER_ABOVE_DOT = 9f
        private const val TEXT_ABOVE_BAR = 3f
    }
}

/**
 * The bars that get their number: the highest ones. A number on every bar would be too much, and without any nobody knows how much
 * a bar is. Two of them are at least [HOURS_BETWEEN_NUMBERS] apart, so there are one or two in the hours that are on the screen.
 */
fun highestBars(hours: List<ChartHour>): Set<Int> {
    fun probability(index: Int) = hours.getOrNull(index)?.probability ?: 0
    val chosen = mutableSetOf<Int>()
    for (index in hours.indices.sortedByDescending(::probability)) {
        val isPeak = probability(index) >= maxOf(probability(index - 1), probability(index + 1))
        if (probability(index) >= NOTABLE_BAR && isPeak && chosen.all { abs(it - index) >= HOURS_BETWEEN_NUMBERS }) chosen += index
    }
    return chosen
}

/**
 * Turns hours into positions. The numbers come from design/widgets-dark.html, which has the chart in
 * a height of 106 and of 186. Heights in between are interpolated. More height goes to both parts.
 *
 * @param slotCount how many hours fit into [width]. [hours] can be fewer, then the end stays empty.
 * @param barText the part of [height] that is kept free between the line and the bars, for numbers above the bars.
 * @param moreLine the part of [height] that only the line gets. So one can see how much warmer an hour is, and the bars stay as they are.
 * @param smallestRange in degrees. A smaller difference does not fill the height of the line: a small change must not look like a big one.
 */
fun chartGeometry(
    hours: List<ChartHour>,
    width: Float,
    height: Float,
    slotCount: Int = CHART_HOURS,
    textSize: Float = 11f,
    barText: Float = 0f,
    moreLine: Float = 0f,
    smallestRange: Double = 3.0,
): ChartGeometry {
    val zones = zones(height - barText - moreLine, moreText = max(0f, textSize - 11f), barText, moreLine)
    val step = (width - 2 * MARGIN) / (slotCount - 1)

    val temperatures = hours.mapNotNull { it.temperature }
    val highest = temperatures.maxOrNull() ?: 0.0
    val lowest = temperatures.minOrNull() ?: 0.0
    val range = max(highest - lowest, smallestRange)
    val top = (highest + lowest + range) / 2

    return ChartGeometry(
        width = width,
        height = height,
        textSize = textSize,
        // Narrower when there is little room, so that there is always space between two bars.
        barWidth = min(BAR_WIDTH, step * MAX_BAR_PART),
        baseline = zones.baseline,
        slots = hours.take(slotCount).mapIndexed { index, hour ->
            ChartSlot(
                hour = hour,
                x = MARGIN + index * step,
                temperatureY = hour.temperature?.let { zones.top + ((top - it) / range).toFloat() * (zones.bottom - zones.top) },
                barTop = hour.probability?.let { zones.baseline - max(MIN_BAR, zones.bars * it.coerceIn(0, 100) / 100) },
            )
        },
    )
}

/** The line lies between [top] and [bottom]. The bars stand on [baseline] and are at most [bars] high. */
private class Zones(val top: Float, val bottom: Float, val bars: Float, val baseline: Float)

private fun zones(height: Float, moreText: Float, barText: Float, moreLine: Float): Zones {
    // Larger text takes its space above the line and below the bars.
    val inner = height - 2 * moreText
    val zones = if (inner < SHORT) {
        val shrink = max(0f, (inner - 42f) / (SHORT - 42f))
        Zones(top = 22f, bottom = 22f + 28f * shrink, bars = 22f * shrink, baseline = max(22f, inner - 20f))
    } else {
        val t = ((inner - SHORT) / (TALL - SHORT)).coerceAtMost(1f)
        val more = max(0f, inner - TALL)
        Zones(top = 22f + 8f * t, bottom = 50f + 42f * t + 0.65f * more, bars = 22f + 14f * t + 0.35f * more, baseline = inner - 20f - 14f * t)
    }
    return Zones(zones.top + moreText, zones.bottom + moreText + moreLine, zones.bars, zones.baseline + moreText + barText + moreLine)
}

/** This hour and the seven after it. */
const val CHART_HOURS = 8
private const val MIN_BAR = 2f
private const val MARGIN = 16f
private const val BAR_WIDTH = 12f
private const val MAX_BAR_PART = 0.64f
private const val HOURS_BETWEEN_NUMBERS = 6

/** In percent. A lower bar is not worth a number. */
private const val NOTABLE_BAR = 20
private const val SHORT = 106f
private const val TALL = 186f
