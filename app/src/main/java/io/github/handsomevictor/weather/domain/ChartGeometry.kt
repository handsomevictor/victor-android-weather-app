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

/** The temperatures at the top and at the bottom of the room for the line. */
data class TemperatureScale(val top: Float, val bottom: Float)

/**
 * The scale on which these hours fill the room. The numbers on the line are always there, so nobody has to read the scale.
 *
 * @param smallestRange in degrees. A smaller difference stays in the middle: a small change must not look like a big one.
 */
fun temperatureScale(hours: List<ChartHour>, smallestRange: Float = 4f): TemperatureScale {
    val temperatures = hours.mapNotNull { it.temperature?.toFloat() }
    val highest = temperatures.maxOrNull() ?: 0f
    val lowest = temperatures.minOrNull() ?: 0f
    val more = max(0f, smallestRange - (highest - lowest)) / 2
    return TemperatureScale(highest + more, lowest - more)
}

/**
 * Two charts in dp, from the top left: the line of the temperatures, and close below it the bars of the rain. Both have the same hours, which
 * stand below the bars. The widgets have their own, see [HoursGeometry].
 */
data class ChartGeometry(
    val width: Float,
    val height: Float,
    val slots: List<ChartSlot>,
    /** The room for the dots of the line. */
    val lineTop: Float,
    val lineBottom: Float,
    /** Where the name of the bars has its room, between the line and the bars. */
    val nameTop: Float,
    val baseline: Float,
    val textSize: Float,
    val barWidth: Float,
) {
    val labelBaseline: Float get() = height - BELOW_LABELS

    /** The same chart with the line on another scale. What does not fit on it lies on the edge of its room, never on the bars. */
    fun on(scale: TemperatureScale): ChartGeometry = copy(
        slots = slots.map { slot ->
            slot.copy(
                temperatureY = slot.hour.temperature?.let {
                    val part = (scale.top - it.toFloat()) / (scale.top - scale.bottom)
                    lineTop + part.coerceIn(0f, 1f) * (lineBottom - lineTop)
                },
            )
        },
    )

    /**
     * The number stands above its dot. When the line comes from high above, it would cross the number, so
     * the number moves up until the line passes below its corners.
     *
     * @param width of the number.
     */
    fun numberBaseline(index: Int, width: Float): Float? {
        val slot = slots[index]
        val y = slot.temperatureY ?: return null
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
        internal const val NUMBER_ABOVE_DOT = 9f
        internal const val TEXT_ABOVE_BAR = 3f
        private const val BELOW_LABELS = 6f
    }
}

/** Whether the bar gets its number. Nearly nothing is not worth one: the bar shows that. */
val ChartHour.hasNumber: Boolean get() = (probability ?: 0) >= NOTABLE

/**
 * Turns hours into positions. The line is on the scale of the first hours, see [ChartGeometry.on] for others.
 *
 * @param step from one hour to the next.
 * @param textSize of all texts. Larger ones get more room.
 * @param nameHeight of the name of the bars, which stands between the two charts.
 */
fun chartGeometry(hours: List<ChartHour>, step: Float, textSize: Float = 11f, nameHeight: Float = 16f): ChartGeometry {
    val lineTop = ChartGeometry.NUMBER_ABOVE_DOT + textSize + 2
    val lineBottom = lineTop + LINE_HEIGHT
    val nameTop = lineBottom + BELOW_LINE
    // Digits are lower than the size of the font.
    val barsTop = nameTop + nameHeight + textSize + ChartGeometry.TEXT_ABOVE_BAR - 1
    val baseline = barsTop + BAR_HEIGHT
    return ChartGeometry(
        width = 2 * CHART_MARGIN + step * (hours.size - 1).coerceAtLeast(1),
        height = baseline + textSize + ABOVE_LABELS,
        lineTop = lineTop,
        lineBottom = lineBottom,
        nameTop = nameTop,
        baseline = baseline,
        textSize = textSize,
        // Narrower when there is little room, so that there is always space between two bars.
        barWidth = min(BAR_WIDTH, step * MAX_BAR_PART),
        slots = hours.mapIndexed { index, hour ->
            ChartSlot(
                hour = hour,
                x = CHART_MARGIN + index * step,
                temperatureY = null,
                barTop = hour.probability?.let { baseline - max(MIN_BAR, BAR_HEIGHT * it.coerceIn(0, 100) / 100) },
            )
        },
    ).on(temperatureScale(hours.take(CHART_HOURS + 1)))
}

/** This hour and the seven after it. */
const val CHART_HOURS = 8
private const val MIN_BAR = 2f
private const val BAR_HEIGHT = 40f
private const val LINE_HEIGHT = 78f

/** From the lowest dot to the name of the bars. */
private const val BELOW_LINE = 5f

/** From the bars to the bottom of the chart, without the text. */
private const val ABOVE_LABELS = 11f

/** Left and right of the first and the last hour. */
const val CHART_MARGIN = 16f
private const val BAR_WIDTH = 14f
private const val MAX_BAR_PART = 0.64f

/** In percent. */
private const val NOTABLE = 10
