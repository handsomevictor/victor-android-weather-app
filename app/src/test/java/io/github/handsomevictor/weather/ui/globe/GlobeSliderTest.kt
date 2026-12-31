package io.github.handsomevictor.weather.ui.globe

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GlobeSliderTest {
    /** The marks of twelve days, as on a phone. */
    private val days = List(12) { 20f + 28 * it }

    private fun shown(width: Float, centers: List<Float> = days) =
        dateStarts(centers, centers.map { width }, room = 350f, gap = 6f).withIndex().filter { it.value != null }.map { it.index }

    /** One date without room must not take the others away. */
    @Test
    fun `there are as many dates as fit, equally far apart`() {
        assertEquals((0..11).toList(), shown(20f))
        assertEquals(listOf(0, 2, 4, 6, 8, 10), shown(45f))
        assertEquals(listOf(0, 3, 6, 9), shown(60f))
        assertEquals(listOf(0, 1), shown(45f, listOf(100f, 220f)))
        assertEquals(emptyList<Int>(), shown(45f, emptyList()))
    }

    @Test
    fun `the first and the last date stay inside, and none touches another`() {
        for (width in 10..160) {
            val starts = dateStarts(days, days.map { width.toFloat() }, room = 350f, gap = 6f).filterNotNull()
            assertTrue(starts.isNotEmpty() && starts.all { it >= 0 && it + width <= 350 }, "$width")
            assertTrue(starts.zipWithNext().all { (a, b) -> b - a >= width + 6 }, "$width")
        }
    }
}
