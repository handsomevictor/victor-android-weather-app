package io.github.handsomevictor.weather.ui.trend

import android.content.res.Resources
import android.icu.text.DateIntervalFormat
import android.icu.util.DateInterval
import android.icu.util.TimeZone
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatDifference
import io.github.handsomevictor.weather.domain.WeekTrend
import io.github.handsomevictor.weather.ui.components.describePrecipitationTotal
import io.github.handsomevictor.weather.ui.components.describeTemperatureDifference
import io.github.handsomevictor.weather.ui.components.formatPrecipitationTotal
import io.github.handsomevictor.weather.ui.components.language
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

/** One line of the card. [description] is the whole line as a sentence, for a screen reader. */
data class WeekText(val dates: String, val temperature: String, val precipitation: String, val description: String)

/** A number with a sign, and a word that says the same. */
fun Resources.write(week: WeekTrend, units: Units): WeekText {
    val temperature = week.temperature?.let { value ->
        Difference(
            // The sign belongs to the number that is shown. "+0°" would be nonsense.
            sign = signOf(value, isShownAsZero = units.temperature.fromCelsiusDifference(abs(value)).roundToInt() == 0),
            number = formatDifference(abs(value), units.temperature),
            spoken = describeTemperatureDifference(abs(value), units.temperature),
        )
    }
    val precipitation = week.precipitation?.let { value ->
        val shown = units.precipitation.shownTotal(abs(value))
        Difference(
            sign = signOf(value, isShownAsZero = shown.isLess || shown.value == 0.0),
            number = formatPrecipitationTotal(abs(value).takeUnless { shown.isLess } ?: 0.0, units.precipitation),
            spoken = describePrecipitationTotal(abs(value), units.precipitation),
        )
    }
    return WeekText(
        dates = dates(week.start, "MMMd"),
        temperature = temperature?.let { it.write(this, R.string.trend_warmer, R.string.trend_colder) }.orEmpty(),
        precipitation = precipitation?.let { it.write(this, R.string.trend_wetter, R.string.trend_drier) }.orEmpty(),
        description = listOfNotNull(
            dates(week.start, "MMMMd"),
            temperature?.say(this, R.string.trend_say_warmer, R.string.trend_say_colder, R.string.trend_say_usual_temperature),
            precipitation?.say(this, R.string.trend_say_wetter, R.string.trend_say_drier, R.string.trend_say_usual_precipitation),
        ).joinToString(getString(R.string.trend_say_separator)),
    )
}

private class Difference(val sign: Int, val number: String, val spoken: String) {
    fun write(texts: Resources, @StringRes more: Int, @StringRes less: Int): String = when (sign) {
        1 -> texts.getString(more, "+$number")
        -1 -> texts.getString(less, "-$number")
        else -> texts.getString(R.string.trend_usual, number)
    }

    fun say(texts: Resources, @StringRes more: Int, @StringRes less: Int, @StringRes usual: Int): String = when (sign) {
        1 -> texts.getString(more, spoken)
        -1 -> texts.getString(less, spoken)
        else -> texts.getString(usual)
    }
}

private fun signOf(value: Double, isShownAsZero: Boolean): Int = when {
    isShownAsZero -> 0
    value > 0 -> 1
    else -> -1
}

/** "Jan 4 – 10" */
private fun Resources.dates(monday: LocalDate, skeleton: String): String {
    fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val format = DateIntervalFormat.getInstance(skeleton, language)
    format.timeZone = TimeZone.GMT_ZONE
    return format.format(DateInterval(monday.millis(), monday.plusDays(6).millis()))
}
