package io.github.handsomevictor.weather.core

import io.kotest.property.Arb
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.arbitrary.enum
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class UnitsTest {
    @Test
    fun `converting and converting back gives the same value`() = runBlocking<Unit> {
        checkAll(Arb.numericDouble(-100.0, 1000.0), Arb.enum<TemperatureUnit>(), Arb.enum<WindUnit>(), Arb.enum<PrecipitationUnit>()) { v, t, w, p ->
            assertEquals(v, t.toCelsius(t.fromCelsius(v)), 1e-9)
            assertEquals(v, w.toKmh(w.fromKmh(v)), 1e-9)
            assertEquals(v, p.toMillimeters(p.fromMillimeters(v)), 1e-9)
        }
    }

    @Test
    fun `known values`() {
        assertEquals(212.0, TemperatureUnit.Fahrenheit.fromCelsius(100.0), 1e-9)
        assertEquals(1.8, TemperatureUnit.Fahrenheit.fromCelsiusDifference(1.0), 1e-9)
        assertEquals(10.0, WindUnit.MetersPerSecond.fromKmh(36.0), 1e-9)
        assertEquals(62.137, WindUnit.MilesPerHour.fromKmh(100.0), 1e-3)
        assertEquals(1.0, PrecipitationUnit.Inches.fromMillimeters(25.4), 1e-9)
    }

    @Test
    fun `temperatures are whole degrees and never minus zero`() {
        assertEquals("6°", formatTemperature(5.6))
        assertEquals("0°", formatTemperature(-0.4))
        assertEquals("42°", formatTemperature(5.6, TemperatureUnit.Fahrenheit))
        assertEquals("-40°", formatTemperature(-40.0, TemperatureUnit.Fahrenheit))
        assertEquals("2°", formatDifference(-1.6))
        assertEquals("3°", formatDifference(-1.6, TemperatureUnit.Fahrenheit))
    }

    @Test
    fun `rain is shown in tenths of a millimetre or hundredths of an inch`() {
        fun mm(value: Double) = PrecipitationUnit.Millimeters.shown(value)
        fun inches(value: Double) = PrecipitationUnit.Inches.shown(value)
        assertEquals(listOf(0.0, 0.1, 2.4, 12.0, 99.9), listOf(0.0, 0.05, 2.44, 12.0, 99.94).map { mm(it).value })
        assertEquals(listOf(100.0, 641.0, 1234.0), listOf(99.96, 640.7, 1234.4).map { mm(it).value }, "large amounts have no tenths")
        assertEquals(listOf(0.0, 0.01, 0.09, 1.0, 9.99), listOf(0.0, 0.2, 2.4, 25.4, 253.8).map { inches(it).value })
        assertEquals(listOf(10.0, 25.2), listOf(254.0, 640.0).map { inches(it).value }, "large amounts have only tenths")
    }

    @Test
    fun `a little rain does not look like none`() {
        assertEquals(ShownAmount(0.1, isLess = true), PrecipitationUnit.Millimeters.shown(0.04))
        assertEquals(ShownAmount(0.01, isLess = true), PrecipitationUnit.Inches.shown(0.1))
        assertEquals(ShownAmount(0.0), PrecipitationUnit.Inches.shown(0.0))
    }

    @Test
    fun `the rain of many days is shown in whole millimetres or tenths of an inch`() {
        assertEquals(listOf(0.0, 8.0, 120.0), listOf(0.0, 7.6, 120.4).map { PrecipitationUnit.Millimeters.shownTotal(it).value })
        assertEquals(listOf(0.0, 0.3, 4.7), listOf(0.0, 7.6, 120.0).map { PrecipitationUnit.Inches.shownTotal(it).value })
    }

    @Test
    fun `snow is shown in whole centimetres or tenths of an inch`() {
        assertEquals(ShownAmount(25.0), PrecipitationUnit.Millimeters.shownSnow(25.3))
        assertEquals(ShownAmount(1.0, isLess = true), PrecipitationUnit.Millimeters.shownSnow(0.3))
        assertEquals(ShownAmount(10.0), PrecipitationUnit.Inches.shownSnow(25.3))
        assertEquals(ShownAmount(3300.0), PrecipitationUnit.Millimeters.shownSnow(3298.0))
    }

    @Test
    fun `rounding changes an amount by half a step at most`() = runBlocking<Unit> {
        checkAll(Arb.numericDouble(0.0, 5_000.0), Arb.enum<PrecipitationUnit>()) { value, unit ->
            val real = unit.fromMillimeters(value)
            val shown = unit.shown(value)
            val finest = if (unit == PrecipitationUnit.Millimeters) 0.1 else 0.01
            val step = if (shown.value < 999.5 * finest) finest else finest * 10
            val isRight = if (shown.isLess) real > 0 && real < shown.value else abs(shown.value - real) <= step / 2 + 1e-9
            assertTrue(isRight, "$value $unit -> $shown")
        }
    }
}
