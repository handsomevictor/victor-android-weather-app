package io.github.handsomevictor.weather.ui.climate

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.DAYS_OF_YEAR
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import io.github.handsomevictor.weather.domain.climate.UnfinishedYear
import io.github.handsomevictor.weather.domain.climate.dayOfYear
import io.github.handsomevictor.weather.domain.climate.monthClimate
import io.github.handsomevictor.weather.domain.climate.yearClimate
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.random.Random

internal val sampleYears = listOf(2023, 2024, 2025)

/** The climate that belongs to these days. @param until the last day of the year that is not over. Null without one. */
internal fun placeClimate(years: List<Int> = sampleYears, until: LocalDate? = null, day: (LocalDate) -> DayClimate): PlaceClimate {
    fun daysOf(from: LocalDate, to: LocalDate) = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.map(day).toList()
    val counted = years.flatMap { daysOf(LocalDate.of(it, 1, 1), LocalDate.of(it, 12, 31)) }
    val months = Month.entries.map { monthClimate(it, counted) }
    val newest = until?.let { daysOf(LocalDate.of(it.year, 1, 1), it) }.orEmpty()
    val days = (counted + newest).groupBy { YearMonth.from(it.date) }
    return PlaceClimate(years, months, yearClimate(counted, months), days, until?.let { UnfinishedYear(it.year, it) })
}

/**
 * Three years at an invented place that look like real ones. The same numbers in every run.
 *
 * @param rainy how many of ten days have rain.
 */
internal fun sampleClimate(mean: Double, swing: Double, rainy: Int, hasSnow: Boolean = false, isSouth: Boolean = false): PlaceClimate {
    val random = Random(rainy)
    var weather = 0.0
    return placeClimate(until = LocalDate.of(2026, 12, 21)) { date ->
        val season = cos((dayOfYear(date) - 14) / DAYS_OF_YEAR.toDouble() * 2 * PI) * (if (isSouth) -1 else 1)
        weather = weather * 0.7 + random.nextDouble(-3.0, 3.0)
        val temperature = mean - swing * season + weather
        val rain = if (random.nextInt(10) < rainy) random.nextDouble(1.0, 22.0) else 0.0
        val freezes = hasSnow && temperature < 1
        val daylight = 43_200 - 15_000 * season
        DayClimate(
            date, temperature + 4, temperature - 4, temperature, rain, if (freezes) rain * 0.7 else 0.0,
            if (hasSnow) max(0.0, 40 * season) else 0.0, random.nextDouble(15.0, 90.0), daylight * random.nextDouble(0.1, 0.7), daylight,
        )
    }
}

internal fun samplePlace(name: String, point: GridPoint = GridPoint.of(48.8584, 2.2945), timezone: String = "Europe/Paris") =
    Place(0, isCurrentLocation = false, name, null, null, null, timezone, point)
