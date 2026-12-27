package io.github.handsomevictor.weather.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** How the next weeks will differ from the usual weather of the season. [weeks] is empty when the source has nothing for a place. */
data class Trend(val zone: ZoneId, val fetchedAt: Instant, val weeks: List<WeekTrend>) {
    /** The weeks that the forecast of the single days does not reach: the third to the sixth. The current week is the first one. */
    fun afterDailyForecast(now: Instant): List<WeekTrend> {
        val monday = now.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return weeks.filter { it.start in monday.plusWeeks(2)..monday.plusWeeks(5) }
    }
}

/** The average of a whole week, a large area and many calculations. */
data class WeekTrend(
    /** Its Monday. */
    val start: LocalDate,
    /** Degrees Celsius. Negative when it will be colder than usual. */
    val temperature: Double?,
    /** Millimetres in the whole week. Negative when there will be less than usual. */
    val precipitation: Double?,
)
