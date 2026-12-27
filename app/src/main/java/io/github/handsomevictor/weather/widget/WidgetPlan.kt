package io.github.handsomevictor.weather.widget

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.util.SizeF
import io.github.handsomevictor.weather.domain.HoursGeometry
import io.github.handsomevictor.weather.domain.areWet
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

// All sizes are in dp, from the upper left corner of the widget.

/** Where letters stand. [edge] is their distance from the left end, or from the right end for the weather of a [WidgetPlan.Shape.Panel]. */
internal data class TextPlace(val edge: Float, val baseline: Float, val size: Float)

internal data class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
    val bottom: Float get() = top + height
}

/** In a row, the first fact begins at the left and the last one ends at the right. */
internal data class FactsPlace(val box: Box, val rows: List<List<Fact>>, val size: Float, val lineHeight: Float) {
    val facts: List<Fact> get() = rows.flatten()
}

/**
 * The rows of the next days. All parts have the same place in every row.
 *
 * @property range how long the bar of the temperatures is. Null where there is no room for it.
 */
internal data class DaysPlace(
    val line: Float, val box: Box, val count: Int, val rowHeight: Float, val size: Float,
    val nameWidth: Float, val hasShortNames: Boolean, val hasChance: Boolean, val column: Float, val range: Float?,
)

/**
 * Where everything is on one widget. Null is not shown.
 *
 * @property weather around the icon and the temperature.
 * @property icon its left end counts like [TextPlace.edge].
 * @property saysWhatToDo there is no weather and little room: "tap to refresh" stands in the place of the temperature.
 */
internal data class WidgetPlan(
    val shape: Shape,
    val size: SizeF,
    val time: TextPlace?,
    val date: TextPlace?,
    val weather: Box,
    val icon: Box?,
    val temperature: TextPlace,
    val condition: TextPlace?,
    val range: TextPlace?,
    val facts: FactsPlace? = null,
    val hours: Box? = null,
    val hourCount: Int = 0,
    val days: DaysPlace? = null,
    val saysWhatToDo: Boolean = false,
) {
    enum class Shape {
        /** The clock at the left and the weather at the right. The hours and the days stand below them, over the whole width. */
        Panel,

        /** Everything begins at the left: beside each other in a low widget, below each other in a narrow one. */
        Start,
    }

    companion object {
        /** The picture of the hours is so much wider at both ends than what stands above it. Only the drop before the first percentage needs it. */
        const val AROUND_HOURS = 11f
    }
}

/** How wide the parts of an hour are at most: its time, its temperature and its chance of rain. */
internal class HourWidths(val label: Float, val number: Float, val chance: Float) {
    /** From the first text to the middle of the first hour. */
    val edge: Float get() = max(max(label, number), HoursGeometry.LEAST_ICON) / 2
}

/**
 * What a widget shows beside the time and the temperature. Everything in the list below contains what the one before it has, with one
 * exception: when the hours have room for the first time, the small facts can make room for them. The hours say more. In the same way the
 * range and the facts make room for a long name of the weather, which is too wide for a narrower widget.
 */
internal data class Wish(
    val condition: Boolean = true, val range: Boolean = true, val facts: Boolean = false, val hours: Boolean = false, val days: Boolean = false,
) {
    companion object {
        val ALL = listOf(
            Wish(condition = false, range = false),
            Wish(range = false),
            Wish(),
            Wish(facts = true),
            Wish(hours = true),
            Wish(facts = true, hours = true),
            Wish(facts = true, hours = true, days = true),
        )
    }
}

/**
 * Finds the place of everything for one size. Launchers have cells of very different sizes, so this does not follow the number of cells. It
 * looks for the longest [Wish] that has room in one of the layouts. What does not fit is left out. Nothing is squeezed.
 *
 * A widget that somebody makes larger must not lose anything. So whether something has room only depends on the least that it needs, and that
 * never grows with the widget. What is left then makes the digits and the picture of the hours larger.
 */
internal class WidgetPlanner(
    private val size: SizeF,
    private val texts: WidgetTexts,
    private val content: WidgetContent,
    private val fontScale: Float,
    private val hourWidths: HourWidths,
) {
    private val available = if (content.state == WidgetState.Loading) USUAL_HOURS else content.hours.size
    private val isWet = content.state != WidgetState.Loading && content.hours.take(USUAL_HOURS).map { it.hour }.areWet()
    private val leastHours = HoursGeometry.leastHeight(fontScale)
    private val goodHours = HoursGeometry.goodHeight(fontScale, isWet)
    private val facts = if (content.state == WidgetState.Loading || content.state == WidgetState.Expired) emptyList() else texts.facts
    private val hasIcon = content.condition != null || content.state == WidgetState.Loading

    /** The empty space inside of the icon at its left, as a part of the size of the digits. */
    private val iconInside = ICON * WeatherIcons.emptyLeft(content.condition, content.isDay)

    /** In the skeleton, the place of the temperature is as wide as this. */
    private val temperature = if (content.state == WidgetState.Loading) "10°" else texts.temperature
    private val timePart = Type.width("00:00", 1f, Type.LIGHT)
    private val temperaturePart = Type.width(temperature, 1f, Type.LIGHT)
    private val iconPart = if (hasIcon) ICON + ICON_GAP else 0f

    /** From the left and right end of the widget to its texts. */
    private val sides = 12 + ((size.width - 110) / 30).coerceIn(0f, 6f)

    private val factText = 12f * fontScale
    private val factHeight = factText * 1.35f

    fun plan(kind: WidgetKind): WidgetPlan {
        val plan = Wish.ALL.asReversed().firstNotNullOf { wish -> best(kind, wish) }
        return if (content.state == WidgetState.Expired && plan.condition == null) plan.withWhatToDo() else plan
    }

    /** A layout that has room for all of this: the one with the most of the facts that matter, and then the one with the largest digits. */
    private fun best(kind: WidgetKind, wish: Wish): WidgetPlan? {
        // What does not exist needs no room. A long name that is wider than the widget does not keep other things away.
        val widest = size.width - 2 * sides
        val real = Wish(
            condition = wish.condition && texts.condition != null && width(texts.condition, factText, Type.MEDIUM) <= widest,
            range = wish.range && texts.range != null && width(texts.range, factText) <= widest,
            facts = wish.facts && facts.any { it.fitted(factText, widest) != null },
            hours = wish.hours && available >= LEAST_HOURS,
            days = wish.days && content.days.size >= LEAST_DAYS && kind != WidgetKind.Weather,
        )
        val large = 13f * fontScale
        val textSizes = if (size.width - 2 * sides >= 150) listOf(large, factText) else listOf(factText)
        fun WidgetPlan.importantFacts() = this.facts?.facts.orEmpty().count { it.isImportant }
        /** One more of the facts that matter, then the chance of rain of every hour. */
        fun WidgetPlan.worth() = 2 * importantFacts() +
            if (this.hours != null && this.hours.height + 0.01f >= HoursGeometry.heightWithChances(fontScale)) 1 else 0
        // Larger letters are better, but not when they cost something.
        fun stack(hasTime: Boolean) = textSizes.mapNotNull { stack(real, it, hasTime) }.maxByOrNull { it.worth() }
        /** The facts that matter are worth more rows, when there is room for them. The days must wait until all of them are there. */
        fun panel(isOnlyChoice: Boolean) = (MOST_FACT_ROWS downTo 1).firstNotNullOfOrNull { rows ->
            textSizes.flatMap { text -> listOf(true, false).mapNotNull { panel(real, text, isOnlyChoice, rows, isRangeInRow = it) } }.maxByOrNull { it.worth() }
        }?.takeIf { plan -> !real.days || plan.importantFacts() == facts.count { it.isImportant && it.fitted(factText, widest) != null } }
        val plans = when (kind) {
            WidgetKind.Clock -> listOf(panel(isOnlyChoice = true) ?: bar(real, hasTime = true))
            WidgetKind.Square -> (panel(isOnlyChoice = false) to stack(hasTime = true)).let { (panel, stack) ->
                // With the hours, the panel has room for a line, and its right half is not empty.
                if (real.hours && panel != null && panel.worth() >= (stack?.worth() ?: 0)) listOf(panel) else listOf(stack, panel)
            }
            WidgetKind.Weather -> listOf(listOfNotNull(beside(real) ?: bar(real, hasTime = false), stack(hasTime = false)).maxByOrNull { it.worth() })
        }.filterNotNull()
        return plans.maxWithOrNull(compareBy({ it.worth() }, { it.temperature.size }))
    }

    /**
     * Without weather, "tap to refresh" matters more than the date or "--". Where there is no room beside the time, it matters more than that
     * too.
     */
    private fun WidgetPlan.withWhatToDo(): WidgetPlan {
        val padding = weather.left
        val room = size.width - 2 * padding
        fun fitting(room: Float) = min(12f * fontScale, 0.98f * room / width(texts.condition, 1f, Type.MEDIUM))
        if (shape == WidgetPlan.Shape.Panel && date != null) return copy(date = null, condition = TextPlace(padding, date.baseline, fitting(room)))
        val beside = if (shape == WidgetPlan.Shape.Panel && time != null) fitting(room - timePart * time.size - SPACE) else 0f
        val words = if (beside >= LEAST_TEXT) beside else fitting(room)
        // In the middle of the line of the digits.
        val place = TextPlace(padding, temperature.baseline - Type.DIGITS * (temperature.size - words) / 2, words)
        return copy(temperature = place, saysWhatToDo = true, time = time.takeIf { shape == WidgetPlan.Shape.Start || beside >= LEAST_TEXT })
    }

    /** How many hours fit side by side, with a time below each of them. */
    private fun hoursIn(width: Float): Int {
        val step = maxOf(hourWidths.label + 5, hourWidths.number + 5, hourWidths.chance + 4, HoursGeometry.LEAST_ICON + 6)
        val fitting = ((width - hourWidths.edge * 2) / step).toInt() + 1
        // More than usual only where they do not stand closer than usual.
        val wanted = max(USUAL_HOURS, (width / WIDE_HOUR).toInt())
        return min(min(fitting, wanted), available).let { if (it < LEAST_HOURS) 0 else it }
    }

    /** @param left where the first hour begins. */
    private fun hoursBox(left: Float, top: Float, width: Float, height: Float) =
        Box(left - WidgetPlan.AROUND_HOURS, top, width + 2 * WidgetPlan.AROUND_HOURS, height)

    private fun width(text: String?, size: Float, face: Typeface = Type.REGULAR) = text?.let { Type.width(it, size, face) } ?: 0f

    private fun nameWidth(size: Float) = width(texts.condition, size, Type.MEDIUM)
    private fun rangeWidth(size: Float) = width(texts.range, size)

    /** The condition and the range in one line. */
    private fun both(size: Float) = nameWidth(size) + WORDS + rangeWidth(size)

    /** As large as wanted, but smaller when the date alone is wider than the widget. The weekdays of a language are not equally long. */
    private fun small(wanted: Float, room: Float) = wanted * min(1f, 0.94f * room / width(texts.date, wanted))

    /** How large the digits can be in a low widget, above something with this [height]. */
    private fun digitsAbove(height: Float) = (size.height - 2 * LEAST_PADDING - height) / Type.DIGITS

    /** The chance of rain of every hour matters more than large digits. Null when not even the hours alone have room in this [height]. */
    private fun digitsAboveHours(height: Float): Float? {
        fun digits(hours: Float) = (height - hours) / Type.DIGITS
        return digits(HoursGeometry.heightWithChances(fontScale)).takeIf { it >= LEAST_ABOVE_CHANCES } ?: digits(leastHours).takeIf { it >= LEAST_ABOVE_HOURS }
    }

    /** What stands in the lines below the large digits at the right: the condition, the range, or both. */
    private class Line(val hasCondition: Boolean, val hasRange: Boolean)

    /**
     * The clock at the left, the weather at the right, and everything else below them.
     *
     * @param isRangeInRow the range, or a long name of the weather, may stand in the row of the facts. Otherwise it gets a line of its own.
     */
    private fun panel(wish: Wish, wantedText: Float, isOnlyChoice: Boolean, mostRows: Int, isRangeInRow: Boolean): WidgetPlan? {
        val room = size.width - 2 * sides
        val text = small(wantedText, room)
        val byWidth = (room - SPACE) / (timePart + iconPart + temperaturePart)
        val isRich = wish.facts || wish.hours || wish.days
        if (!isOnlyChoice && isRich && byWidth < LEAST_RICH) return null

        // Beside the date is the best place. What has no room there comes first in the row of the facts, or gets a line of its own.
        val besideDate = room - width(texts.date, text) - SPACE
        val first = when {
            wish.condition && wish.range && both(text) <= besideDate -> Line(hasCondition = true, hasRange = true)
            wish.condition && nameWidth(text) <= besideDate -> Line(hasCondition = true, hasRange = false)
            else -> Line(hasCondition = false, hasRange = wish.range && rangeWidth(text) <= besideDate)
        }
        val others = listOfNotNull(
            texts.condition?.takeIf { wish.condition && !first.hasCondition }?.let { Fact(it) }, texts.range?.takeIf { wish.range && !first.hasRange }?.let { Fact(it) },
        )
        fun rows(others: List<Fact>) = if (wish.facts) factRows(room, others, if (wish.hours) mostRows else 1) else emptyList()
        val withOthers = rows(others)
        // Only together with something else. Otherwise they stand better below the temperature.
        val hasOthersInRow = isRangeInRow && others.isNotEmpty() && withOthers.flatten().run { containsAll(others) && size > others.size }
        val rows = if (hasOthersInRow || others.isEmpty()) withOthers else rows(emptyList())
        if (wish.facts && rows.isEmpty()) return null
        val factsHigh = factsHeight(rows.size)
        val lines = listOf(first) + when {
            others.isEmpty() || hasOthersInRow -> emptyList()
            others.size == 1 -> listOf(Line(hasCondition = !first.hasCondition && wish.condition, hasRange = !first.hasRange && wish.range))
            both(text) <= room -> listOf(Line(hasCondition = true, hasRange = true))
            else -> listOf(Line(hasCondition = true, hasRange = false), Line(hasCondition = false, hasRange = true))
        }
        if (lines.size > 1 && !isOnlyChoice && byWidth < LEAST_WITH_LINES) return null
        val lineHeight = text + 7
        val allLines = UNDER_DIGITS + 1.24f * text + (lines.size - 1) * lineHeight
        // A wider widget has a larger text, but that must not push anything away.
        val wantedLines = allLines + (lines.size + 0.24f) * (wantedText - text)

        val most = 44 + ((size.height - 240) / 7.5f).coerceIn(0f, 12f)
        val high = size.height
        val upper = when {
            wish.facts && wish.hours -> 14 + ((high - 196) * 0.07f).coerceIn(0f, 4f)
            wish.hours -> 11 + ((high - 113) * 0.1f).coerceIn(0f, 7f)
            else -> if (wish.facts) FACTS_PADDING else LEAST_PADDING
        }
        val gap = 7 + ((high - 196) / 12).coerceIn(0f, 7f)
        val hourCount = if (wish.hours) hoursIn(room) else 0
        if (wish.hours && hourCount == 0) return null
        val daysIn = if (wish.days) days(room) ?: return null else null
        var row1 = max(DAY_ROW, factText * 1.2f + 11)
        var dayCount = 0
        // How large the digits can be because of the height.
        val byHeight = when {
            wish.days -> {
                val above = 2 * upper + Type.DIGITS * most + allLines + gap + if (wish.facts) factsHigh + gap else 0f
                dayCount = min(content.days.size, ((high - above - goodHours - 22 - DAYS_LINE) / row1).toInt())
                if (dayCount < LEAST_DAYS) return null
                most
            }
            // First comes the chance of rain of every hour, then the line, then large digits. The rest is for the hours.
            wish.facts && wish.hours -> {
                val left = high - 2 * upper - allLines - gap - factsHigh - gap
                fun digits(hours: Float) = ((left - hours) / Type.DIGITS).takeIf { it >= LEAST_ABOVE_FACTS }
                digits(HoursGeometry.heightWithLine(fontScale)) ?: digits(HoursGeometry.heightWithChances(fontScale)) ?: return null
            }
            wish.hours -> digitsAboveHours(high - 2 * upper - wantedLines - HOURS_GAP) ?: return null
            wish.facts -> ((high - 2 * upper - allLines - HOURS_GAP - factHeight) / Type.DIGITS).also { if (it < LEAST_ABOVE_FACTS) return null }
            else -> digitsAbove(allLines)
        }
        // Counted with the wanted text: a wider widget has a larger one, but that must not push the date away.
        val hasLine = byHeight - 1.24f * (wantedText - text) / Type.DIGITS >= LEAST_ABOVE_LINE
        if (!hasLine && (wish.condition || wish.range || wantedText > factText)) return null
        val digits = min(min(most, if (hasLine) byHeight else digitsAbove(0f)), byWidth)

        val base = upper + Type.DIGITS * digits
        val headerEnd = base + if (hasLine) allLines else 0f
        val end = high - upper
        // Without the hours, the rest stands in the middle.
        val shift = if (wish.hours) 0f else (end - headerEnd - if (wish.facts) HOURS_GAP + factHeight else 0f) / 2 * if (wish.facts) 0.7f else 1f
        val baseline = base + shift
        fun line(index: Int) = baseline + UNDER_DIGITS + text + index * lineHeight

        // More height does not make the line of the hours much better. So first the rows of the days get more space.
        val above = headerEnd + (if (wish.facts) gap + factsHigh else 0f) + if (wish.facts || wish.days || end - headerEnd - gap >= goodHours) gap else HOURS_GAP
        val gaps = if (wish.facts) 2 else 1
        val extra = (end - above - (if (dayCount == 0) 0f else DAYS_LINE + dayCount * row1) - GREAT_HOURS).coerceAtLeast(0f)
        if (dayCount > 0) row1 += min(extra / 2 / dayCount, MORE_FOR_A_DAY)
        val more = min(extra / 4 / gaps, 6f)
        val daysHeight = if (dayCount == 0) 0f else DAYS_LINE + dayCount * row1
        val factsTop = if (wish.hours) headerEnd + gap + more else end - shift - factHeight

        val condition = lines.indexOfFirst { it.hasCondition }
        val range = lines.indexOfFirst { it.hasRange }
        return WidgetPlan(
            WidgetPlan.Shape.Panel, size,
            time = TextPlace(sides - Type.before("0", digits, Type.LIGHT), baseline, digits),
            date = if (hasLine) TextPlace(sides, line(0), text) else null,
            weather = Box(sides, baseline - Type.DIGITS * digits, digits * (iconPart + temperaturePart), Type.DIGITS * digits),
            icon = iconAt(sides + digits * (temperaturePart + ICON_GAP), baseline, digits),
            temperature = TextPlace(sides - Type.after(temperature, digits, Type.LIGHT), baseline, digits),
            condition = if (condition < 0) null else TextPlace(sides + if (condition == range) rangeWidth(text) + WORDS else 0f, line(condition), text),
            range = if (range < 0) null else TextPlace(sides, line(range), text),
            facts = if (rows.isEmpty()) null else factsPlace(rows, factsTop, room),
            hours = if (hourCount == 0) null else hoursBox(sides, above + gaps * more, room, end - daysHeight - above - gaps * more),
            hourCount = hourCount,
            days = daysIn?.copy(line = end - daysHeight + DAYS_LINE / 2 + 1, box = Box(sides, end - dayCount * row1, room, dayCount * row1), count = dayCount, rowHeight = row1),
        )
    }

    /** As much about a day as has room: a short date is better than no bar, and a bar is less important than the numbers. */
    private fun days(room: Float): DaysPlace? {
        val column = texts.days.flatMap { listOf(it.low, it.high) }.maxOf { width(it, factText, Type.MEDIUM) } + 1
        val chance = Type.width(texts.widestChance, factText, Type.REGULAR) + 1
        fun place(isLong: Boolean, hasChance: Boolean, leastRange: Float?): DaysPlace? {
            val name = texts.days.maxOf { width(if (isLong) it.name else it.shortName, factText, Type.MEDIUM) } + 1
            val left = room - name - DAY_ICON_PLACE - (if (hasChance) DAY_DROP_PLACE + chance else 0f) - 2 * column - if (leastRange == null) DAY_SPACE else 2 * DAY_SPACE
            if (left < (leastRange ?: 0f)) return null
            return DaysPlace(0f, Box(0f, 0f, 0f, 0f), 0, 0f, factText, name, !isLong, hasChance, column, leastRange?.let { min(0.36f * room, left) })
        }
        return place(isLong = true, hasChance = true, leastRange = 48f) ?: place(isLong = false, hasChance = true, leastRange = 32f)
            ?: place(isLong = true, hasChance = true, leastRange = null) ?: place(isLong = false, hasChance = true, leastRange = null)
            ?: place(isLong = true, hasChance = false, leastRange = null) ?: place(isLong = false, hasChance = false, leastRange = null)
    }

    /**
     * The facts in one row, or in more when those that matter have no room in one. They come in their order after [first]. One of them that has
     * no room ends it, because a wider widget with that one must not lose the next one. Only when all of them are there, the others fill what is
     * left. The short words are only for a widget that has no room for all of them otherwise.
     */
    private fun factRows(room: Float, first: List<Fact>, mostRows: Int): List<List<Fact>> =
        listOf(facts.map { it.fitted(factText, room) ?: it }, facts.map { it.shorter() })
            .map { factRows(room, first, it, mostRows) }.maxBy { rows -> rows.flatten().count { it.isImportant } }

    private fun factRows(room: Float, first: List<Fact>, facts: List<Fact>, mostRows: Int): List<List<Fact>> {
        fun hasRoom(row: List<Fact>) = row.size <= MOST_FACTS && row.map { factWidth(it, factText) }.sum() + (row.size - 1) * FACT_GAP <= room
        val important = first + facts.filter { it.isImportant && factWidth(it, factText) <= room }
        val inOneRow = important.indices.map { it + 1 }.lastOrNull { hasRoom(important.take(it)) } ?: 0
        /** The first [count] of them in as few rows as possible, which are as equally long as possible. */
        fun split(count: Int) = (2..min(mostRows, count)).firstNotNullOfOrNull { rows ->
            important.take(count).inRows(rows).filter { it.all(::hasRoom) }.minByOrNull { split -> split.maxOf { it.size } - split.minOf { it.size } }
        }
        val rows = (important.size downTo inOneRow + 1).firstNotNullOfOrNull(::split) ?: listOf(important.take(inOneRow))
        if (rows.flatten().size < important.size) return rows.filter { it.isNotEmpty() }

        val last = rows.last().toMutableList()
        val most = if (rows.size == 1) MOST_FACTS else rows.first().size
        for (fact in facts) if (!fact.isImportant && last.size < most && hasRoom(last + fact)) last += fact
        return (rows.dropLast(1) + listOf(last)).filter { it.isNotEmpty() }
    }

    /** All ways to do this without changing the order. The first ones have the most in the first rows. */
    private fun <T> List<T>.inRows(count: Int): List<List<List<T>>> =
        if (count == 1) listOf(listOf(this)) else (size - count + 1 downTo 1).flatMap { first -> drop(first).inRows(count - 1).map { listOf(take(first)) + it } }

    /** Of [count] rows of facts below each other. */
    private fun factsHeight(count: Int) = if (count == 0) 0f else count * factHeight + (count - 1) * BETWEEN_FACTS

    private fun factsPlace(rows: List<List<Fact>>, top: Float, room: Float): FactsPlace {
        // The space between two rows belongs to both of them.
        val between = if (rows.size > 1) BETWEEN_FACTS else 0f
        return FactsPlace(Box(sides, top - between / 2, room, rows.size * (factHeight + between)), rows, factText, factHeight + between)
    }

    private fun factWidth(fact: Fact, size: Float) = fact.width(size)

    /** In as many words as have room, or null when there is none for it. */
    private fun Fact.fitted(size: Float, room: Float): Fact? = listOf(this, shorter()).firstOrNull { factWidth(it, size) <= room }

    private fun iconAt(edge: Float, baseline: Float, digits: Float): Box? {
        if (!hasIcon) return null
        val side = ICON * digits
        return Box(edge, baseline - Type.DIGITS * digits / 2 - side / 2, side, side)
    }

    /** One row of a launcher: the clock, the weather and the next hours beside each other. */
    private fun bar(wish: Wish, hasTime: Boolean): WidgetPlan? {
        if (!wish.hours || wish.facts || wish.days || size.height < leastHours + 2 * LEAST_ABOVE_BAR) return null
        val room = size.width - 2 * sides
        val text = if (hasTime) small(factText, room * 0.5f) else factText
        val space = 16 + ((size.width - 280) / 10).coerceIn(0f, 6f)
        val hasBoth = wish.condition && wish.range
        return listOf(1, 2).mapNotNull { lines ->
            if (lines == 2 && !hasBoth) return@mapNotNull null
            val below = UNDER_DIGITS + 1.24f * text + (lines - 1) * (text + 7)
            val words = when {
                lines == 2 -> max(nameWidth(text), rangeWidth(text))
                hasBoth -> both(text)
                else -> max(if (wish.condition) nameWidth(text) else 0f, if (wish.range) rangeWidth(text) else 0f)
            }
            /** The clock with the space after it. */
            fun clock(digits: Float) = if (hasTime) max(timePart * digits, width(texts.date, text)) + space else 0f
            fun hoursLeft(digits: Float) = clock(digits) + max(digits * (iconPart + temperaturePart), words) + space
            // The number of hours does not follow the height: larger digits must not push one of them away.
            val count = max(hoursIn(room - hoursLeft(USUAL_BESIDE_HOURS)), LEAST_HOURS)
            // Without a clock, a sentence about rain says more than so few hours.
            if (!hasTime && count <= LEAST_HOURS) return@mapNotNull null
            val byHeight = min(42f, digitsAbove(below))
            if (byHeight < LEAST_ABOVE_HOURS) return@mapNotNull null
            val digits = (generateSequence(byHeight) { it - 1 }.takeWhile { it > LEAST_ABOVE_HOURS } + LEAST_ABOVE_HOURS).firstOrNull { hoursIn(room - hoursLeft(it)) >= count }
                ?: return@mapNotNull null
            val top = (size.height - Type.DIGITS * digits - below) / 2
            val baseline = top + Type.DIGITS * digits
            fun line(index: Int) = baseline + UNDER_DIGITS + text + index * (text + 7)
            val x = sides + clock(digits)
            val left = sides + hoursLeft(digits)
            // As high as the rest, but never less than it needs.
            val hoursEnd = line(lines - 1) + 0.24f * HoursGeometry.LABEL * fontScale
            val hoursHigh = HoursGeometry.heightWithChances(fontScale).takeIf { it <= size.height - 2 * LEAST_ABOVE_BAR } ?: leastHours
            val hoursTop = min(max(LEAST_ABOVE_BAR, top - 6), hoursEnd - hoursHigh).coerceAtLeast(LEAST_ABOVE_BAR)
            WidgetPlan(
                WidgetPlan.Shape.Start, size,
                time = if (hasTime) TextPlace(sides - Type.before("0", digits, Type.LIGHT), baseline, digits) else null,
                date = if (hasTime) TextPlace(sides, line(0), text) else null,
                weather = Box(x, top, digits * (iconPart + temperaturePart), Type.DIGITS * digits),
                icon = iconAt(x - iconInside * digits, baseline, digits),
                temperature = TextPlace(x + digits * iconPart - Type.before(temperature, digits, Type.LIGHT), baseline, digits),
                condition = if (wish.condition) TextPlace(x, line(0), text) else null,
                range = if (wish.range) TextPlace(x + if (hasBoth && lines == 1) nameWidth(text) + WORDS else 0f, line(lines - 1), text) else null,
                hours = hoursBox(left, hoursTop, size.width - sides - left, max(hoursEnd - hoursTop, hoursHigh)),
                hourCount = count,
            )
        }.maxWithOrNull(compareBy({ it.hourCount }, { it.temperature.size }))
    }

    /** The weather without a clock, in a widget with three columns: the words stand beside the digits, and the rest below them. */
    private fun beside(wish: Wish): WidgetPlan? {
        if (!wish.condition && !wish.range) return null
        val room = size.width - 2 * sides
        val lines = listOf(wish.condition, wish.range).count { it }
        val text = factText
        val words = max(if (wish.condition) nameWidth(text) else 0f, if (wish.range) rangeWidth(text) else 0f)
        val wordsHigh = 0.72f * text + (lines - 1) * (text + 7)
        val upper = upper()
        val rows = if (wish.facts) factRows(room, emptyList(), mostRows = 1).ifEmpty { return null } else emptyList()
        val hourCount = if (wish.hours) hoursIn(room).also { if (it == 0) return null } else 0
        // Together with the facts, the hours only come with their chance of rain. Otherwise it would go away when the facts come.
        val hoursHigh = if (wish.facts) HoursGeometry.heightWithChances(fontScale) else leastHours
        val below = (if (wish.facts) BLOCK_GAP + factHeight else 0f) + if (wish.hours) BLOCK_GAP + hoursHigh else 0f
        val least = if (wish.hours) LEAST_ABOVE_HOURS else LEAST_ABOVE_FACTS
        val left = size.height - 2 * upper - below
        val byHeight = if (wish.hours && !wish.facts) digitsAboveHours(left + leastHours) else left / Type.DIGITS
        if (byHeight == null || wish.hours && byHeight < LEAST_BESIDE_WORDS) return null
        val digits = minOf(44f, byHeight, (room - WORDS_SPACE - words) / (iconPart + temperaturePart))
        if (digits < least || left < wordsHigh) return null

        val blockHigh = max(Type.DIGITS * digits, wordsHigh)
        val spare = left - blockHigh
        // The hours get what is left. Without them, everything stands in the middle.
        val top = upper + if (wish.hours) 0f else spare / if (wish.facts) 3 else 2
        val baseline = top + (blockHigh + Type.DIGITS * digits) / 2
        val x = sides + digits * (iconPart + temperaturePart) + WORDS_SPACE
        val firstLine = top + (blockHigh - wordsHigh) / 2 + 0.72f * text
        val rowTop = top + blockHigh + BLOCK_GAP + if (wish.hours) 0f else spare / 3
        val hoursTop = top + blockHigh + BLOCK_GAP + if (wish.facts) factHeight + BLOCK_GAP else 0f
        return WidgetPlan(
            WidgetPlan.Shape.Start, size,
            time = null, date = null,
            weather = Box(sides, baseline - Type.DIGITS * digits, digits * (iconPart + temperaturePart), Type.DIGITS * digits),
            icon = iconAt(sides - iconInside * digits, baseline, digits),
            temperature = TextPlace(sides + digits * iconPart - Type.before(temperature, digits, Type.LIGHT), baseline, digits),
            condition = if (wish.condition) TextPlace(x, firstLine, text) else null,
            range = if (wish.range) TextPlace(x, firstLine + if (lines == 2) text + 7 else 0f, text) else null,
            facts = if (wish.facts) factsPlace(rows, rowTop, room) else null,
            hours = if (wish.hours) hoursBox(sides, hoursTop, room, size.height - upper - hoursTop) else null,
            hourCount = hourCount,
        )
    }

    /** Above and below everything in a widget where all things begin at the left. */
    private fun upper() = (0.1f * size.height).coerceIn(7f, 16f)

    /** 2x2, and 2x1 without a clock: everything below each other. */
    private fun stack(wish: Wish, wantedText: Float, hasTime: Boolean): WidgetPlan? {
        // The facts need much less than the hours. So here they do not make room for them.
        if (wish.days || wish.hours && !wish.facts && facts.isNotEmpty()) return null
        val upper = upper()
        val room = size.width - 2 * sides
        val high = size.height - 2 * upper
        val text = if (hasTime) small(wantedText, room) else wantedText
        val lineHeight = text + 7

        // One line when the condition and the range fit beside each other, otherwise one for each.
        val hasBoth = wish.condition && wish.range
        val isOneLine = hasBoth && both(text) <= room
        val lines = if (isOneLine) 1 else listOf(wish.condition, wish.range).count { it }
        if (wish.condition && nameWidth(text) > room || wish.range && rangeWidth(text) > room) return null
        val fitting = if (wish.facts) facts.mapNotNull { it.fitted(text, room) }.ifEmpty { return null } else emptyList()
        val hourCount = if (wish.hours) hoursIn(room).also { if (it == 0) return null } else 0

        fun timeSize(digits: Float) = min(digits, (room - 1) / timePart)
        fun weatherSize(digits: Float) = min(if (hasTime) 0.85f * digits else digits, (room - 1) / (iconPart + temperaturePart))
        val clockLines = UNDER_DIGITS + 1.24f * text
        // Always with the chance of rain. There is room for it as soon as the hours have a row of their own.
        val hoursHigh = HoursGeometry.heightWithChances(fontScale)
        fun rest(text: Float) = (if (hasTime) UNDER_DIGITS + 1.24f * text + BLOCK_GAP else 0f) +
            (if (lines == 0) 0f else UNDER_DIGITS + 1.24f * text + (lines - 1) * (text + 7)) + if (wish.hours) BLOCK_GAP + hoursHigh else 0f
        /** Counted without the width: a narrower widget has smaller digits and texts, but that must not make room for more than in a wider one. */
        fun needed(digits: Float) = rest(wantedText) + Type.DIGITS * digits * (if (hasTime) 1.85f else 1f)
        val least = when {
            wish.facts || wish.hours -> if (hasTime) 42f else 40f
            lines > 0 -> if (hasTime) 25f else 22f
            else -> 12f
        }
        var factCount = 0
        if (wish.facts) {
            factCount = ((high - needed(least)) / (wantedText + 7)).toInt().coerceAtMost(min(fitting.size, if (hasTime) 2 else 3))
            if (factCount < 1) return null
        }
        if (high - factCount * (wantedText + 7) < needed(least)) return null
        val left = high - rest(text) - factCount * lineHeight
        // The icon is higher than the digits. Without some air, the sun would touch the date or the end of the widget.
        fun digitsHigh(digits: Float) = Type.DIGITS * ((if (hasTime) timeSize(digits) else 0f) + weatherSize(digits))
        val air = if (lines == 0) 0f else if (hasTime) (0.4f * (left - digitsHigh(least))).coerceIn(0f, 8f) else 6f
        val digits = generateSequence(if (hasTime) 54f else 44f) { it - 0.5f }.first { it <= least || digitsHigh(it) <= left - air }
        val clock = timeSize(digits)
        val weather = weatherSize(digits)
        val free = left - digitsHigh(digits)
        val hoursHeight = hoursHigh + if (wish.hours) min(0.6f * free, goodHours - hoursHigh) else 0f
        val spare = free - (hoursHeight - hoursHigh)
        val blocks = listOf(hasTime, true, wish.hours).count { it }
        val between = if (blocks > 1) spare / (blocks - 1) else 0f
        val loose = if (blocks == 1) min(spare / 2, 6f) else 0f

        var y = upper + if (blocks == 1) max((spare - loose) / 2, min(spare - loose, 4f)) else 0f
        val time = if (hasTime) TextPlace(sides - Type.before("0", clock, Type.LIGHT), y + Type.DIGITS * clock, clock) else null
        val date = time?.let { TextPlace(sides, it.baseline + UNDER_DIGITS + text, text) }
        if (hasTime) y += Type.DIGITS * clock + clockLines + BLOCK_GAP + between
        val numbers = y + Type.DIGITS * weather
        fun line(index: Int) = numbers + UNDER_DIGITS + text + loose + index * lineHeight
        return WidgetPlan(
            WidgetPlan.Shape.Start, size,
            time = time, date = date,
            weather = Box(sides, y, weather * (iconPart + temperaturePart), Type.DIGITS * weather),
            icon = iconAt(sides - iconInside * weather, numbers, weather),
            temperature = TextPlace(sides + weather * iconPart - Type.before(temperature, weather, Type.LIGHT), numbers, weather),
            condition = if (wish.condition) TextPlace(sides, line(0), text) else null,
            range = if (wish.range) TextPlace(sides + if (isOneLine) nameWidth(text) + WORDS else 0f, line(lines - 1), text) else null,
            facts = if (factCount == 0) null else FactsPlace(Box(sides, line(lines) - text * 1.12f, room, factCount * lineHeight), fitting.take(factCount).map(::listOf), text, lineHeight),
            hours = if (wish.hours) hoursBox(sides, size.height - upper - hoursHeight, room, hoursHeight) else null,
            hourCount = hourCount,
        )
    }

    private companion object {
        /** With smaller digits, a widget with a clock is too narrow to have more than the weather of now beside each other. */
        const val LEAST_RICH = 30f

        /** With smaller digits, the lines below them would be wider than they are. */
        const val LEAST_WITH_LINES = 24f

        /** Smaller texts are hard to read. */
        const val LEAST_TEXT = 10f

        // With smaller digits, there is no line of text, no row of facts and there are no hours below them.
        const val LEAST_ABOVE_LINE = 20f
        const val LEAST_ABOVE_FACTS = 36f
        const val LEAST_ABOVE_HOURS = 24f

        /** A narrow widget has digits of this size anyway. So a wider one must not have larger ones instead of the chance of rain. */
        const val LEAST_ABOVE_CHANCES = 30f

        /** The same for the hours below the weather without a clock. Below smaller digits, a sentence about rain says more than they do. */
        const val LEAST_BESIDE_WORDS = 27f

        /** Digits of this size leave room for the hours beside them. */
        const val USUAL_BESIDE_HOURS = 34f

        // Above and below everything: in the lowest widgets, with a row of facts, and the hours beside the clock.
        const val LEAST_PADDING = 9f
        const val FACTS_PADDING = 11f
        const val LEAST_ABOVE_BAR = 8f
        const val HOURS_GAP = 8f

        const val USUAL_HOURS = 8
        const val LEAST_HOURS = 3
        const val WIDE_HOUR = 46f
        const val LEAST_DAYS = 2

        /** Side of the icon beside the temperature and the space after it, as parts of the size of the digits. */
        const val ICON = 1.05f
        const val ICON_GAP = 0.09f

        /** From large digits to the top of the text below them. */
        const val UNDER_DIGITS = 8f

        /** Between the clock and the weather. */
        const val SPACE = 14f

        /** Between the temperature and the words beside it. */
        const val WORDS_SPACE = 14f

        /** Between two words in one line. */
        const val WORDS = 8f
        const val BLOCK_GAP = 10f

        const val MOST_FACTS = 4
        const val MOST_FACT_ROWS = 3
        const val FACT_GAP = 12f

        /** Between two rows of facts. */
        const val BETWEEN_FACTS = 5f

        const val DAY_ROW = 27f

        /** The line above the days with the space around it. */
        const val DAYS_LINE = 17f
        const val MORE_FOR_A_DAY = 8f

        /** With more height than this, the line does not say more. */
        const val GREAT_HOURS = 170f
    }
}

// The row of a day, as in widget_day.xml.
internal const val DAY_ICON = 19f
internal const val DAY_SPACE = 10f
internal const val DAY_ICON_PLACE = DAY_SPACE + DAY_ICON

/** The drop with the spaces around it. */
internal const val DAY_DROP_PLACE = 12f + 9f + 3f

internal const val FACT_ICON = 1.05f
internal const val FACT_ICON_GAP = 4f

/** With its icon. */
internal fun Fact.width(size: Float): Float = Type.width(text, size, Type.REGULAR) + 1 + if (icon == null) 0f else size * FACT_ICON + FACT_ICON_GAP

/** Measures text as Android will draw it. */
internal object Type {
    val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** The font that has the arrows depends on the language, and the launcher can have another one than the app. So they always use this one. */
    val LANGUAGE: Locale = Locale.ENGLISH

    /** The height of digits, as a part of the size of the text. */
    const val DIGITS = 0.711f

    private fun paint(face: Typeface) = Paint().apply {
        // In a small size the letters are rounded to whole pixels.
        textSize = LARGE
        typeface = face
        textLocale = LANGUAGE
        fontFeatureSettings = "tnum"
    }

    fun width(text: String, size: Float, face: Typeface): Float = paint(face).measureText(text) * size / LARGE

    /** The empty space at the left of the first letter. Without it, large and small texts below each other do not seem to begin at the same line. */
    fun before(text: String, size: Float, face: Typeface): Float = bounds(text, face).left * size / LARGE

    fun after(text: String, size: Float, face: Typeface): Float = width(text, size, face) - bounds(text, face).right * size / LARGE

    private fun bounds(text: String, face: Typeface) = Rect().also { paint(face).getTextBounds(text, 0, text.length, it) }

    fun ascent(size: Float, face: Typeface): Float = -paint(face).fontMetrics.ascent * size / LARGE
    fun height(size: Float, face: Typeface): Float = paint(face).fontMetrics.run { descent - ascent } * size / LARGE

    private const val LARGE = 200f
}
