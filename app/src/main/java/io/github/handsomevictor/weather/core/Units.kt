package io.github.handsomevictor.weather.core

import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Data is always stored in Celsius, km/h and millimetres. These convert it for display. */
enum class TemperatureUnit {
    Celsius,
    Fahrenheit,
    ;

    fun fromCelsius(value: Double) = if (this == Celsius) value else value * 9 / 5 + 32
    fun toCelsius(value: Double) = if (this == Celsius) value else (value - 32) * 5 / 9

    /** A difference has no offset: 1 degree Celsius warmer is 1.8 degrees Fahrenheit warmer. */
    fun fromCelsiusDifference(value: Double) = if (this == Celsius) value else value * 9 / 5
}

enum class WindUnit(private val perKmh: Double) {
    KilometersPerHour(1.0),
    MetersPerSecond(1 / 3.6),
    MilesPerHour(1 / 1.609344),
    ;

    fun fromKmh(value: Double) = value * perKmh
    fun toKmh(value: Double) = value / perKmh
}

enum class PrecipitationUnit(private val perMillimeter: Double) {
    Millimeters(1.0),
    Inches(1 / 25.4),
    ;

    fun fromMillimeters(value: Double) = value * perMillimeter
    fun toMillimeters(value: Double) = value / perMillimeter

    /** Rain, or snow that has melted: tenths of a millimetre or hundredths of an inch. */
    fun shown(millimeters: Double): ShownAmount = ShownAmount.of(fromMillimeters(millimeters), steps = if (this == Millimeters) 10 else 100)

    /** The rain of many days: whole millimetres or tenths of an inch. */
    fun shownTotal(millimeters: Double): ShownAmount =
        ShownAmount.of(fromMillimeters(millimeters), steps = if (this == Millimeters) 1 else 10)

    /** How deep the snow is: whole centimetres, or tenths of an inch. */
    fun shownSnow(centimeters: Double): ShownAmount =
        if (this == Millimeters) ShownAmount.of(centimeters, steps = 1) else ShownAmount.of(fromMillimeters(centimeters * 10), steps = 10)
}

/** A number as it is shown. With [isLess] it is less than [value]: a little rain must not look like none. */
data class ShownAmount(val value: Double, val isLess: Boolean = false) {
    companion object {
        /** @param steps in how many parts one unit is divided. Three digits are enough: from 1000 parts on, they are ten times as large. */
        fun of(value: Double, steps: Int): ShownAmount {
            val perUnit = if ((value * steps).roundToLong() < 1_000) steps.toDouble() else steps / 10.0
            val rounded = (value * perUnit).roundToLong()
            return if (value > 0 && rounded == 0L) ShownAmount(1 / perUnit, isLess = true) else ShownAmount(rounded / perUnit)
        }
    }
}

/** In which units the user wants to read. */
data class Units(
    val temperature: TemperatureUnit = TemperatureUnit.Celsius,
    val wind: WindUnit = WindUnit.KilometersPerHour,
    val precipitation: PrecipitationUnit = PrecipitationUnit.Millimeters,
)

/** "6°" or "-1°". Never "-0°". */
fun formatTemperature(celsius: Double, unit: TemperatureUnit = TemperatureUnit.Celsius): String = "${unit.fromCelsius(celsius).roundToInt()}°"

/** "2°" for a difference of 2 degrees, in either direction. */
fun formatDifference(celsius: Double, unit: TemperatureUnit = TemperatureUnit.Celsius): String =
    "${unit.fromCelsiusDifference(celsius).roundToInt().absoluteValue}°"
