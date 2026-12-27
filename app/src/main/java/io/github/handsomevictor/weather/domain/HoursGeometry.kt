package io.github.handsomevictor.weather.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A piece of a smooth line from one point to the next one, with the two control points of a Bézier curve. */
data class CurvePart(val x1: Float, val y1: Float, val c1y: Float, val x2: Float, val y2: Float, val c2y: Float) {
    /** The control points are a third of the way from the ends, so that x grows evenly. */
    val c1x: Float get() = x1 + (x2 - x1) / 3
    val c2x: Float get() = x2 - (x2 - x1) / 3

    fun yAt(x: Float): Float {
        val t = ((x - x1) / (x2 - x1)).coerceIn(0f, 1f)
        val rest = 1 - t
        return rest * rest * rest * y1 + 3 * rest * rest * t * c1y + 3 * rest * t * t * c2y + t * t * t * y2
    }
}

/** Where the chance of rain of one hour stands: its number, and before it perhaps a [drop]. [start] is the left end of both. */
data class ChancePlace(val start: Float, val baseline: Float, val drop: Drop?) {
    /** An empty one is only an outline: it stays dry. */
    enum class Drop { Full, Empty }
}

/**
 * The next hours in a widget. Every hour is a column: from the top to the bottom the temperature on a line, the chance of rain with a bar, the
 * weather as an icon, and the time. All numbers are in dp, from the upper left corner.
 *
 * With little height, the bars, the line and the chance of rain go away one after the other, always for all hours together. Nothing gets
 * smaller than it can be read.
 */
data class HoursGeometry(
    val width: Float,
    val height: Float,
    /** The middle of every hour. */
    val columns: List<Float>,
    /** The line goes through these. Null where the temperature is not known, everywhere when there is no room for a line. */
    val points: List<Float?>,
    val curve: List<CurvePart>,
    /** Where the numbers stand. */
    val numbers: List<Float?>,
    /** The upper ends of the bars. Null with a small chance of rain, or without room for bars. */
    val bars: List<Float?>,
    val barsBottom: Float,
    val barWidth: Float,
    /** The percentages. Null only where the chance is not known, everywhere when there is no room for them. */
    val chances: List<ChancePlace?>,
    val iconTop: Float,
    val iconSize: Float,
    val labels: Float,
    val textScale: Float,
) {
    val step: Float get() = if (columns.size > 1) columns[1] - columns[0] else width
    val numberSize: Float get() = NUMBER * textScale
    val chanceSize: Float get() = CHANCE * textScale
    val labelSize: Float get() = LABEL * textScale

    companion object {
        /** The sizes of the texts. */
        const val NUMBER = 12f
        const val CHANCE = 10.5f
        const val LABEL = 10.5f

        const val LEAST_ICON = 16f
        const val MOST_ICON = 23f

        /** How high digits are, as a part of the size of the text. */
        const val DIGITS = 0.72f

        /** In percent. Less than that has no bar: many tiny bars say nothing and look like a broken line. The number is there anyway. */
        const val NOTABLE = 20

        /** So much height do the numbers, the icons and the times need. */
        fun leastHeight(textScale: Float) = (NUMBER * DIGITS + LABEL * DIGITS + LABEL * BELOW_BASELINE) * textScale + 2 * GAP + LEAST_ICON

        /** So much is necessary for the chance of rain too. */
        fun heightWithChances(textScale: Float) = leastHeight(textScale) + CHANCE * DIGITS * textScale + GAP

        /** So much is necessary for a line. */
        fun heightWithLine(textScale: Float) = heightWithChances(textScale) + ABOVE_LINE + LEAST_LINE + BELOW_LINE - GAP

        /** With a line, and bars when it rains, that one can read well. */
        fun goodHeight(textScale: Float, isWet: Boolean) = heightWithLine(textScale) + if (isWet) 42 else 14
    }
}

/** Whether there are bars in the picture of these hours. */
fun List<ChartHour>.areWet(): Boolean = any { (it.probability ?: 0) >= HoursGeometry.NOTABLE }

/**
 * @param edge from the left end to the middle of the first hour, and from the middle of the last one to the right end.
 * @param numberWidths of the temperatures, so that the line does not cross them.
 * @param chanceWidths of the percentages. All of them must have room beside each other.
 * @param dropWidth of the drop before a percentage, with the space between them.
 */
fun hoursGeometry(
    hours: List<ChartHour>, width: Float, height: Float, edge: Float, textScale: Float, numberWidths: List<Float>, chanceWidths: List<Float>, dropWidth: Float,
): HoursGeometry {
    val step = if (hours.size > 1) (width - 2 * edge) / (hours.size - 1) else 0f
    val columns = hours.indices.map { if (hours.size == 1) width / 2 else edge + it * step }
    val label = HoursGeometry.LABEL * textScale
    val number = HoursGeometry.NUMBER * textScale * HoursGeometry.DIGITS
    val chance = HoursGeometry.CHANCE * textScale * HoursGeometry.DIGITS

    val labels = height - BELOW_BASELINE * label
    val iconSize = min((0.14f * height).coerceIn(HoursGeometry.LEAST_ICON, HoursGeometry.MOST_ICON), max(HoursGeometry.LEAST_ICON, step - 8))
    val iconTop = labels - label * HoursGeometry.DIGITS - GAP - iconSize
    val barsBottom = iconTop - GAP
    /** The highest place for the line. */
    val top = number + ABOVE_LINE

    val room = barsBottom - top
    val hasChances = hours.any { it.probability != null } && barsBottom - chance - GAP >= number - ROUNDING
    val barsHigh = 0.42f * (room - chance)
    val hasBars = hasChances && hours.areWet() && barsHigh >= LEAST_BARS
    val lineBottom = barsBottom - when {
        hasBars -> barsHigh.coerceAtMost(MOST_BARS) + chance + ABOVE_BAR + GAP
        hasChances -> chance + BELOW_LINE
        else -> BELOW_LINE
    }
    val hasLine = lineBottom - top >= LEAST_LINE - ROUNDING

    val points = if (hasLine) temperaturePlaces(hours, top, lineBottom) else hours.map { null }
    val curve = smoothCurve(columns, points)
    val flat = if (hasChances) barsBottom - chance - GAP - ((room + ABOVE_LINE - chance - GAP) / 2).coerceIn(0f, MORE_WITHOUT_LINE) else barsBottom
    val numbers = hours.mapIndexed { i, hour ->
        val half = numberWidths[i] / 2
        val x = columns[i]
        val y = points[i]
        when {
            hour.temperature == null -> null
            y == null -> flat.takeUnless { hasLine }
            else -> {
                // The highest place of the line below the number.
                val under = curve.filter { it.x2 > x - half && it.x1 < x + half }
                    .flatMap { part -> (0..4).map { part.yAt((x - half + it * half / 2).coerceIn(part.x1, part.x2)) } }
                (under + y).min() - ABOVE_LINE + 1
            }
        }
    }
    val bars = hours.map { hour ->
        hour.probability?.takeIf { hasBars && it >= HoursGeometry.NOTABLE }
            ?.let { barsBottom - max(MIN_BAR, barsHigh.coerceAtMost(MOST_BARS) * it.coerceAtMost(100) / 100) }
    }
    // Every percentage stands on its bar. Without a bar, it stands where the bar would begin.
    val places = if (hasChances) chancePlaces(hours, columns, width, chanceWidths, dropWidth) else hours.map { null }
    return HoursGeometry(
        width, height, columns, points, curve, numbers, bars, barsBottom, barWidth = min(0.4f * step, 14f),
        chances = places.mapIndexed { i, place -> place?.copy(baseline = bars[i]?.minus(ABOVE_BAR) ?: barsBottom) },
        iconTop, iconSize, labels, textScale,
    )
}

/**
 * The drop says what a percentage is about. Every hour in which rain is possible has one. A dry hour has none: a row of drops would look like
 * rain. When it is dry all the time, or when the hours are too close to each other for so many drops, one before the first percentage says it
 * for all of them.
 */
private fun chancePlaces(
    hours: List<ChartHour>, columns: List<Float>, width: Float, chanceWidths: List<Float>, dropWidth: Float,
): List<ChancePlace?> {
    fun places(drop: ChancePlace.Drop, isInTheMiddle: Boolean, hasDrop: (Int) -> Boolean) =
        hours.indices.filter { hours[it].probability != null }.associateWith { i ->
            val before = if (hasDrop(i)) dropWidth else 0f
            val start = columns[i] - chanceWidths[i] / 2 - if (isInTheMiddle) before / 2 else before
            ChancePlace(start.coerceAtMost(width - before - chanceWidths[i]).coerceAtLeast(0f), 0f, drop.takeIf { hasDrop(i) })
        }
    fun Map<Int, ChancePlace>.haveRoom() = entries.zipWithNext().all { (a, b) ->
        b.value.start - a.value.start - chanceWidths[a.key] - (if (a.value.drop == null) 0f else dropWidth) >= BETWEEN_CHANCES
    }
    fun isPossible(i: Int) = (hours[i].probability ?: 0) > 0
    val first = hours.indexOfFirst { it.probability != null }
    fun atTheFirstOne(drop: ChancePlace.Drop) = places(drop, isInTheMiddle = false) { it == first }
    val shown = when {
        hours.indices.none(::isPossible) -> atTheFirstOne(ChancePlace.Drop.Empty)
        else -> places(ChancePlace.Drop.Full, isInTheMiddle = true, ::isPossible).takeIf { it.haveRoom() } ?: atTheFirstOne(ChancePlace.Drop.Full)
    }.takeIf { it.haveRoom() } ?: places(ChancePlace.Drop.Full, isInTheMiddle = false) { false }
    return hours.indices.map { shown[it] }
}

private fun temperaturePlaces(hours: List<ChartHour>, top: Float, bottom: Float): List<Float?> {
    val temperatures = hours.mapNotNull { it.temperature }
    val highest = temperatures.maxOrNull() ?: 0.0
    val lowest = temperatures.minOrNull() ?: 0.0
    // A small change must not look like a big one.
    val range = max(highest - lowest, SMALLEST_RANGE)
    val upper = (highest + lowest + range) / 2
    return hours.map { hour -> hour.temperature?.let { top + ((upper - it) / range).toFloat() * (bottom - top) } }
}

/**
 * A smooth line through all points that never goes higher or lower than its points: a curve must not show a temperature that nobody has
 * forecast. See "monotone cubic interpolation" by Fritsch and Carlson.
 */
internal fun smoothCurve(xs: List<Float>, ys: List<Float?>): List<CurvePart> {
    val slopes = xs.indices.map { i ->
        fun rise(from: Int): Float? {
            val (a, b) = (ys.getOrNull(from) ?: return null) to (ys.getOrNull(from + 1) ?: return null)
            return (b - a) / (xs[from + 1] - xs[from])
        }
        val before = rise(i - 1)
        val after = rise(i)
        when {
            before == null || after == null -> before ?: after ?: 0f
            before * after <= 0 -> 0f
            else -> (before + after) / 2 * min(1f, 3 * min(abs(before), abs(after)) / abs((before + after) / 2))
        }
    }
    return (0 until xs.size - 1).mapNotNull { i ->
        val third = (xs[i + 1] - xs[i]) / 3
        val (y1, y2) = (ys[i] ?: return@mapNotNull null) to (ys[i + 1] ?: return@mapNotNull null)
        CurvePart(xs[i], y1, y1 + third * slopes[i], xs[i + 1], y2, y2 - third * slopes[i + 1])
    }
}

/** Between the rows. */
private const val GAP = 5f

/** From the line to the number above it, and to the percentage below it. The dot of this moment is larger than the line. */
private const val ABOVE_LINE = 8f
private const val BELOW_LINE = 7f

/** From a bar to its percentage. */
private const val ABOVE_BAR = 3f

/** A line that goes less up and down than this looks like a mistake. */
private const val LEAST_LINE = 10f

/** Without a line, the temperatures can stand so much further above the percentages. */
private const val MORE_WITHOUT_LINE = 3f

/** Lower bars are only dots. */
private const val LEAST_BARS = 14f
private const val MOST_BARS = 40f

/** What letters need below the line they stand on, as a part of their size. */
private const val BELOW_BASELINE = 0.24f
private const val SMALLEST_RANGE = 4.0
private const val MIN_BAR = 5f
private const val BETWEEN_CHANCES = 4f

/** The heights are sums of the same parts in another order. */
private const val ROUNDING = 0.01f
