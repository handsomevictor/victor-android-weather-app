package io.github.handsomevictor.weather.ui.components

import android.content.res.Resources
import android.text.format.DateFormat
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.domain.ChartHour
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** What a screen reader says instead of a chart: about the next hours like [describe], and shortly about the [later] ones. */
fun Resources.describe(hours: List<ChartHour>, later: List<ChartHour>, zone: ZoneId, unit: TemperatureUnit): String? {
    val soon = describe(hours, zone, unit) ?: return null
    val temperatures = later.mapNotNull { hour -> hour.temperature?.let { unit.fromCelsius(it).roundToInt() } }
    if (temperatures.isEmpty()) return soon
    val locale = textLocale
    // The date with the day of the week, as in the lines of the forecast. Chinese has no space between the day and the time.
    val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEMMMMdHm").replace("EH", "E H")
    fun ChartHour.name() = DateTimeFormatter.ofPattern(pattern, locale).format(time.atZone(zone))
    val wettest = later.maxByOrNull { it.probability ?: 0 }
    val probability = wettest?.probability ?: 0
    val chance = getString(nameOfChanceInSentence(canSnow = later.any { it.canSnow }))
    return if (probability == 0) {
        getString(R.string.chart_description_later_dry, soon, later.last().name(), temperatures.min(), temperatures.max(), chance)
    } else {
        getString(
            R.string.chart_description_later, soon, later.last().name(), temperatures.min(), temperatures.max(), probability,
            wettest!!.name(), chance,
        )
    }
}

/** What a screen reader says instead of a chart. */
fun Resources.describe(hours: List<ChartHour>, zone: ZoneId, unit: TemperatureUnit = TemperatureUnit.Celsius): String? {
    val temperatures = hours.mapNotNull { hour -> hour.temperature?.let { unit.fromCelsius(it).roundToInt() } }
    if (temperatures.isEmpty()) return null
    val wettest = hours.maxByOrNull { it.probability ?: 0 }
    val probability = wettest?.probability ?: 0
    val chance = getString(nameOfChanceInSentence(canSnow = hours.any { it.canSnow }))
    return if (probability == 0) {
        getString(R.string.chart_description_dry, hours.size, temperatures.min(), temperatures.max(), chance)
    } else {
        getString(
            R.string.chart_description, hours.size, temperatures.min(), temperatures.max(), probability,
            wettest!!.time.atZone(zone).hour.toString(), chance,
        )
    }
}
