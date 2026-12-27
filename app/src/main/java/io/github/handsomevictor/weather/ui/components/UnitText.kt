package io.github.handsomevictor.weather.ui.components

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.text.NumberFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.ShownAmount
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.WindUnit
import java.util.Locale
import kotlin.math.roundToInt

// Temperatures need no resources, see formatTemperature and formatDifference in core/Units.kt.

/** "25 km/h" */
fun Resources.formatWind(kmh: Double, unit: WindUnit): String = write(ShownAmount(unit.shown(kmh)), unit.label)

/** "2.4 mm" or "0.09 in". "<0.1 mm" for less than that. */
fun Resources.formatPrecipitation(millimeters: Double, unit: PrecipitationUnit): String = write(unit.shown(millimeters), unit.label)

/** "8 mm" or "0.3 in", for the rain of many days. */
fun Resources.formatPrecipitationTotal(millimeters: Double, unit: PrecipitationUnit): String =
    write(unit.shownTotal(millimeters), unit.label)

/** "25 cm" or "9.8 in" */
fun Resources.formatSnowDepth(centimeters: Double, unit: PrecipitationUnit): String = write(unit.shownSnow(centimeters), unit.snowLabel)

/** "25 kilometres per hour". A screen reader would spell "km/h". */
fun Resources.describeWind(kmh: Double, unit: WindUnit): String = say(
    ShownAmount(unit.shown(kmh)),
    when (unit) {
        WindUnit.KilometersPerHour -> MeasureUnit.KILOMETER_PER_HOUR
        WindUnit.MetersPerSecond -> MeasureUnit.METER_PER_SECOND
        WindUnit.MilesPerHour -> MeasureUnit.MILE_PER_HOUR
    },
)

/** "2.4 millimetres", for a screen reader. */
fun Resources.describePrecipitation(millimeters: Double, unit: PrecipitationUnit): String =
    say(unit.shown(millimeters), unit.measure)

/** "8 millimetres", for a screen reader. */
fun Resources.describePrecipitationTotal(millimeters: Double, unit: PrecipitationUnit): String =
    say(unit.shownTotal(millimeters), unit.measure)

/** "2 degrees Celsius", for a screen reader. */
fun Resources.describeTemperatureDifference(celsius: Double, unit: TemperatureUnit): String = say(
    ShownAmount(unit.fromCelsiusDifference(celsius).roundToInt().toDouble()),
    if (unit == TemperatureUnit.Celsius) MeasureUnit.CELSIUS else MeasureUnit.FAHRENHEIT,
)

/** "25 centimetres", for a screen reader. */
fun Resources.describeSnowDepth(centimeters: Double, unit: PrecipitationUnit): String =
    say(unit.shownSnow(centimeters), if (unit == PrecipitationUnit.Millimeters) MeasureUnit.CENTIMETER else MeasureUnit.INCH)

/** "°C". The numbers on the pages have only a "°", a legend needs the whole unit. */
@get:StringRes
val TemperatureUnit.label: Int
    get() = when (this) {
        TemperatureUnit.Celsius -> R.string.unit_celsius
        TemperatureUnit.Fahrenheit -> R.string.unit_fahrenheit
    }

/** "km/h" */
@get:StringRes
val WindUnit.label: Int
    get() = when (this) {
        WindUnit.KilometersPerHour -> R.string.unit_kmh
        WindUnit.MetersPerSecond -> R.string.unit_ms
        WindUnit.MilesPerHour -> R.string.unit_mph
    }

/** "mm" */
@get:StringRes
val PrecipitationUnit.label: Int
    get() = when (this) {
        PrecipitationUnit.Millimeters -> R.string.unit_mm
        PrecipitationUnit.Inches -> R.string.unit_inch
    }

private val PrecipitationUnit.measure: MeasureUnit
    get() = if (this == PrecipitationUnit.Millimeters) MeasureUnit.MILLIMETER else MeasureUnit.INCH

@get:StringRes
private val PrecipitationUnit.snowLabel: Int
    get() = if (this == PrecipitationUnit.Millimeters) R.string.unit_cm else R.string.unit_inch

/** The language of the texts. It is not the first one of the phone when the app does not know that one. */
internal val Resources.language: Locale get() = Locale.forLanguageTag(getString(R.string.widget_language))

private fun WindUnit.shown(kmh: Double): Double = fromKmh(kmh).roundToInt().toDouble()

private fun Resources.write(amount: ShownAmount, @StringRes unit: Int): String {
    val number = NumberFormat.getInstance(language).apply { maximumFractionDigits = 2 }.format(amount.value)
    val text = getString(R.string.unit_value, number, getString(unit))
    return if (amount.isLess) getString(R.string.unit_less, text) else text
}

private fun Resources.say(amount: ShownAmount, unit: MeasureUnit): String {
    val text = MeasureFormat.getInstance(language, MeasureFormat.FormatWidth.WIDE).format(Measure(amount.value, unit))
    return if (amount.isLess) getString(R.string.unit_less_spoken, text) else text
}
