package io.github.handsomevictor.weather.domain.alerts

import java.time.Instant

/** The same times without overlaps, in order. The higher level counts, and neighbours with the same level become one part. */
fun List<AlertPeriod>.merged(): List<AlertPeriod> {
    val borders = flatMap { listOf(it.start, it.end) }.distinct().sorted()
    val result = mutableListOf<AlertPeriod>()
    for ((start, end) in borders.zipWithNext()) {
        val level = filter { it.start <= start && it.end >= end }.maxOfOrNull { it.level } ?: continue
        val last = result.lastOrNull()
        if (last != null && last.end == start && last.level == level) {
            result[result.lastIndex] = last.copy(end = end)
        } else {
            result += AlertPeriod(start, end, level)
        }
    }
    return result
}

/** The parts that lead up to [time] without a gap. The last one ends there. */
internal fun List<AlertPeriod>.leadingTo(time: Instant): List<AlertPeriod> {
    val result = ArrayDeque<AlertPeriod>()
    var next = time
    for (part in merged().filter { it.start < time }.asReversed()) {
        if (part.end < next) break
        result.addFirst(if (part.end > next) part.copy(end = next) else part)
        next = part.start
    }
    return result
}

/** The same alert at other times. Null when no part of them has a duration. */
fun Alert.withPeriods(parts: List<AlertPeriod>): Alert? {
    val merged = parts.merged().ifEmpty { return null }
    return copy(level = merged.maxOf { it.level }, start = merged.first().start, end = merged.last().end, periods = merged)
}

/**
 * The parts with the level of the alert that are not over at [now], one after the other. A time beside that level has to be one of
 * these: before, between and after them the alert can have a lower level, or none. When all of them are over it is the last one,
 * because then the app has not looked at the alert since. So there is always one.
 */
fun Alert.partsAtItsLevel(now: Instant): List<AlertPeriod> {
    val parts = periods.filter { it.level == level }.ifEmpty { listOf(AlertPeriod(start, end, level)) }
    return parts.filter { it.end > now }.ifEmpty { parts.takeLast(1) }
}

/**
 * What is left of the alert at [now]. Its level is the highest one that is in force or still ahead. How it has begun stays, but what
 * lies before a gap is dropped when it is over. Null when all of it is over.
 */
internal fun Alert.leftAt(now: Instant): Alert? {
    val ahead = periods.filter { it.end > now }.ifEmpty { return null }
    return withPeriods(periods.leadingTo(ahead.first().start) + ahead)?.copy(level = ahead.maxOf { it.level })
}
