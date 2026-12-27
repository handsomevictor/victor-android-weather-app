package io.github.handsomevictor.weather.domain.climate

import java.time.LocalDate

/** How many full years the statistics use. The year that is not over yet comes on top, only to look at. */
const val CLIMATE_YEARS = 3

/** From this much rain or melted snow on, a day counts as a day with rain or snow. Weather services count the same way. */
const val WET_DAY_MM = 1.0

/** What the weather was on one day at one place. The [date] is a day there, not where the phone is. Every value can be missing. */
data class DayClimate(
    val date: LocalDate,
    val maxTemperature: Double? = null,
    val minTemperature: Double? = null,
    val meanTemperature: Double? = null,
    /** Rain and melted snow in mm. */
    val precipitation: Double? = null,
    /** New snow in cm. */
    val snowfall: Double? = null,
    /** The deepest snow on the ground during this day, in cm. */
    val snowDepth: Double? = null,
    /** The strongest gust in km/h. */
    val windGusts: Double? = null,
    /** In seconds. */
    val sunshine: Double? = null,
    /** From sunrise to sunset, in seconds. */
    val daylight: Double? = null,
) {
    val isWet: Boolean get() = precipitation != null && precipitation >= WET_DAY_MM
}
