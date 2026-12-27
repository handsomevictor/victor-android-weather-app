package io.github.handsomevictor.weather.core

import io.kotest.property.Arb
import io.kotest.property.arbitrary.numericDouble
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Locale

class GridPointTest {
    @Test
    fun `text has two decimals in every language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("48.86,2.29", GridPoint.of(48.8584, 2.2945).id)
            assertEquals("-0.05,-0.10", GridPoint.of(-0.0512, -0.1).id)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `both sides of the date line are the same line`() =
        assertEquals(GridPoint.of(0.0, 180.0), GridPoint.of(0.0, -180.0))

    @Test
    fun `rounding moves a place less than a kilometre and the id can be read back`() = runBlocking<Unit> {
        checkAll(Arb.numericDouble(-90.0, 90.0), Arb.numericDouble(-180.0, 180.0)) { latitude, longitude ->
            val point = GridPoint.of(latitude, longitude)
            assertTrue(Math.abs(point.latitude - latitude) <= 0.00501)
            assertEquals(point, GridPoint.parse(point.id))
            assertTrue(point.id.matches(Regex("""-?\d{1,2}\.\d\d,-?\d{1,3}\.\d\d""")))
        }
    }

    @Test
    fun `refuses what is not a position`() {
        assertThrows<IllegalArgumentException> { GridPoint.of(Double.NaN, 0.0) }
        assertThrows<IllegalArgumentException> { GridPoint.of(0.0, Double.NaN) }
        assertThrows<IllegalArgumentException> { GridPoint.of(90.1, 0.0) }
    }

    @Test
    fun `distance between Paris and London`() =
        assertEquals(344.0, GridPoint.of(48.86, 2.35).distanceKm(GridPoint.of(51.51, -0.13)), 2.0)
}
