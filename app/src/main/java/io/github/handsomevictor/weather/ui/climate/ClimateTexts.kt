package io.github.handsomevictor.weather.ui.climate

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.ui.components.describePrecipitation
import io.github.handsomevictor.weather.ui.components.describeSnowDepth
import io.github.handsomevictor.weather.ui.components.describeWind
import io.github.handsomevictor.weather.ui.components.formatPrecipitation
import io.github.handsomevictor.weather.ui.components.formatSnowDepth
import io.github.handsomevictor.weather.ui.components.formatWind
import io.github.handsomevictor.weather.ui.components.label
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** A text, and what a screen reader says instead of it. It would spell "mm" and "km/h". */
@Immutable
data class Phrase(val text: String, val spoken: String = text)

/** Writes the numbers of the climate pages in the language and in the units of the user. */
internal class ClimateTexts(private val resources: Resources, private val units: Units) {
    /** The language of the texts. It is not the first one of the phone when the app does not know that one. */
    private val locale: Locale = Locale.forLanguageTag(resources.getString(R.string.widget_language))
    val months: List<String> = resources.getStringArray(R.array.climate_months).toList()
    val shortMonths: List<String> = resources.getStringArray(R.array.climate_months_short).toList()

    fun get(id: Int, vararg values: Any): String = resources.getString(id, *values)

    /** @param values the ones that are phrases are written in the text, and spoken in the other one. */
    fun phrase(id: Int, vararg values: Any) = Phrase(
        get(id, *values.map { if (it is Phrase) it.text else it }.toTypedArray()),
        get(id, *values.map { if (it is Phrase) it.spoken else it }.toTypedArray()),
    )

    /** "7°" */
    fun degrees(celsius: Double): String = formatTemperature(celsius, units.temperature)

    /** "7.4°", to compare values that are close to each other. */
    fun exactDegrees(celsius: Double): String = "${decimal(units.temperature.fromCelsius(celsius))}°"

    /** "115 mm", for one month or a whole year. */
    fun rain(millimeters: Double) = Phrase(
        resources.formatPrecipitation(millimeters, units.precipitation), resources.describePrecipitation(millimeters, units.precipitation),
    )

    /** "32 cm" */
    fun snow(centimeters: Double) = Phrase(
        resources.formatSnowDepth(centimeters, units.precipitation), resources.describeSnowDepth(centimeters, units.precipitation),
    )

    /** "50 km/h" */
    fun wind(kmh: Double) = Phrase(resources.formatWind(kmh, units.wind), resources.describeWind(kmh, units.wind))

    /** A mean of one day in three years. The sentences for it are built in another way than the ones with a number. */
    fun isLessThanADay(count: Double): Boolean = count > 0 && count.roundToInt() == 0

    /** "14 days". Also "less than 1 day", where it stands alone. */
    fun days(count: Double): String = if (isLessThanADay(count)) {
        get(R.string.climate_less_than_a_day)
    } else {
        resources.getQuantityString(R.plurals.climate_days, count.roundToInt(), count.roundToInt())
    }

    /** "14" for a table that says already that these are days. */
    fun dayCount(count: Double): Phrase = if (isLessThanADay(count)) {
        Phrase(get(R.string.climate_less_than_one), get(R.string.climate_less_than_a_day))
    } else {
        Phrase(whole(count))
    }

    /** "10 h 13 min" */
    fun duration(seconds: Double): Phrase {
        val all = (seconds / 60).roundToInt()
        val (hours, minutes) = all / 60 to all % 60
        val text = when {
            hours == 0 -> get(R.string.climate_minutes, minutes)
            minutes == 0 -> get(R.string.climate_hours, whole(hours.toDouble()))
            else -> get(R.string.climate_hours_minutes, hours, minutes)
        }
        return Phrase(text, spoken(hours, minutes))
    }

    /** "10 hours, 13 minutes" */
    private fun spoken(hours: Int, minutes: Int): String {
        val parts = listOfNotNull(
            Measure(hours, MeasureUnit.HOUR).takeIf { hours > 0 },
            Measure(minutes, MeasureUnit.MINUTE).takeIf { minutes > 0 || hours == 0 },
        )
        return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE).formatMeasures(*parts.toTypedArray())
    }

    /** The sun can be up or down for the whole day near the poles. */
    fun daylight(seconds: Double): Phrase = when {
        seconds >= FULL_DAY -> Phrase(get(R.string.metric_sun_up))
        seconds <= 0 -> Phrase(get(R.string.metric_sun_down))
        else -> duration(seconds)
    }

    fun hours(seconds: Double): Phrase =
        (seconds / 3_600).let { Phrase(get(R.string.climate_hours, whole(it)), spoken(it.roundToInt(), minutes = 0)) }

    /** "March 14" */
    fun date(date: LocalDate): String = get(R.string.climate_date, months[date.monthValue - 1], date.dayOfMonth)

    /** "2023–2025", or "2022, 2024–2025" when a year is missing between them. */
    fun years(years: List<Int>): String {
        val runs = mutableListOf<IntRange>()
        for (year in years.sorted()) {
            val last = runs.lastOrNull()
            if (last != null && last.last == year - 1) runs[runs.lastIndex] = last.first..year else runs += year..year
        }
        val separator = get(R.string.climate_list_separator)
        return runs.joinToString(separator) { if (it.first == it.last) "${it.first}" else "${it.first}–${it.last}" }
    }

    /** "2023", or "2023, 2025". */
    fun someYears(years: List<Int>): String = get(R.string.climate_years, years.joinToString(get(R.string.climate_list_separator)))

    /** The numbers beside an axis: "0", "50", "100", or "0.0", "0.5", "1.0". */
    fun ticks(values: List<Double>): List<String> {
        val areWhole = values.all { abs(it - it.roundToInt()) < 0.01 }
        return values.map { if (areWhole) whole(it) else decimal(it) }
    }

    /** The same for rain. The unit is written once, at the highest line. */
    fun rainTicks(values: List<Double>): List<String> =
        ticks(values).let { it.dropLast(1) + get(R.string.unit_value, it.last(), get(units.precipitation.label)) }

    fun whole(value: Double): String = NumberFormat.getIntegerInstance(locale).format(value.roundToInt().toLong())

    /** Never "-0.0". */
    private fun decimal(value: Double): String = String.format(locale, "%.1f", if (abs(value) < 0.05) 0.0 else value)

    private companion object {
        /** The data can be some seconds below 24 hours on the first day without a sunset. */
        const val FULL_DAY = 86_340.0
    }
}

/** "9° / 4°": the highest and the lowest temperature of a day. Null when one of them is not known. */
fun DayClimate.highLow(resources: Resources, unit: TemperatureUnit = TemperatureUnit.Celsius): String? {
    val high = formatTemperature(maxTemperature ?: return null, unit)
    return resources.getString(R.string.climate_high_low, high, formatTemperature(minTemperature ?: return null, unit))
}
