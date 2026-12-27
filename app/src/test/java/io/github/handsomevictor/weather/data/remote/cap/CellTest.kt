package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.alerts.Outline
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.random.Random

class CellTest {
    @ParameterizedTest
    @CsvSource(
        "48.86,   2.29,  48.5,    2.0",
        "43.50,   7.00,  43.5,    7.0",
        "-20.88, 55.45, -21.0,   55.0",
        "-0.01,  -0.01, -0.5,    -0.5",
        "0.00,  179.99,  0.0,   179.5",
        "0.00, -180.00,  0.0,  -180.0",
        "90.00,   0.00, 90.0,     0.0",
    )
    fun `places close to each other share a cell`(latitude: Double, longitude: Double, south: Double, west: Double) {
        val cell = Cell.of(GridPoint.of(latitude, longitude))
        assertEquals(Cell(south, west), cell)
        with(cell.box) {
            assertTrue(this.south >= -90 && north <= 90 && this.west >= -180 && east <= 180)
            assertTrue(latitude in this.south..north && longitude in this.west..east)
        }
    }

    @Test
    fun `an outline far away is nothing, and one around the cell is the box`() {
        val box = Cell(48.5, 2.0).box
        assertNull(ring("10,2 20,2 20,3 10,2").clippedTo(box))
        val all = checkNotNull(ring("0,-20 60,-20 60,20 0,20 0,-20").clippedTo(box))
        assertEquals(setOf(box.south, box.north), all.latitudes.toSet())
        assertEquals(setOf(box.west, box.east), all.longitudes.toSet())
    }

    @Test
    fun `cutting an outline changes nothing for a place in the cell`() = runBlocking<Unit> {
        val cell = Cell(48.5, 2.0)
        checkAll(Arb.list(Arb.int(), 3..12), Arb.int(0..49), Arb.int(0..49)) { numbers, y, x ->
            val points = numbers.map { Random(it) }.map { it.nextDouble(46.0, 52.0) to it.nextDouble(-1.0, 6.0) }
            val whole = (points + points.first()).let { all -> Ring(all.map { it.first }, all.map { it.second }) }
            val cut = whole.clippedTo(cell.box)
            val place = GridPoint.of(48.5 + y / 100.0, 2.0 + x / 100.0)
            assertEquals(whole.isAround(place), cut != null && cut.isAround(place))
            assertEquals(whole.isCloserThanOneKilometre(place), cut != null && cut.isCloserThanOneKilometre(place))
        }
    }

    private fun ring(text: String) = text.split(' ').map { it.split(',').map(String::toDouble) }
        .let { all -> Ring(all.map { it[0] }, all.map { it[1] }) }

    private fun Ring.outline() = Outline(latitudes.toDoubleArray(), longitudes.toDoubleArray())
    private fun Ring.isAround(point: GridPoint) = outline().isCrossedOddly(point)
    private fun Ring.isCloserThanOneKilometre(point: GridPoint) = outline().kilometresFrom(point) <= 1
}
