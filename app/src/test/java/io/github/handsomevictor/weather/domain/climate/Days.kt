package io.github.handsomevictor.weather.domain.climate

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.cos

/** Every day of the given years, made with [day]. */
internal fun daysOf(vararg years: Int, day: (LocalDate) -> DayClimate = { DayClimate(it) }): List<DayClimate> =
    years.flatMap { year -> (1..LocalDate.of(year, 1, 1).lengthOfYear()).map { day(LocalDate.ofYearDay(year, it)) } }

internal fun daysOf(month: Month, vararg years: Int, day: (LocalDate) -> DayClimate): List<DayClimate> =
    years.flatMap { year -> (1..YearMonth.of(year, month).lengthOfMonth()).map { day(LocalDate.of(year, month, it)) } }

/** A year with its coldest day in the middle of January, or of July. */
internal fun seasons(isSouth: Boolean, mean: Double = 10.0, swing: Double = 15.0): (LocalDate) -> DayClimate = { date ->
    val angle = (dayOfYear(date) - 14) / DAYS_OF_YEAR.toDouble() * 2 * PI
    val temperature = mean - swing * cos(angle) * (if (isSouth) -1 else 1)
    DayClimate(date, maxTemperature = temperature + 4, minTemperature = temperature - 4, meanTemperature = temperature)
}
