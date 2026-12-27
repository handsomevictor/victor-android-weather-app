package io.github.handsomevictor.weather.ui.weather.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everything in pixels, with one pixel for one dp. */
class DropsTest {
    private val width = 411f
    private val height = 900f

    private fun rain(layer: Layer, seconds: Double, slant: Float = 0f) =
        layer.countOn(width, height, 1f, slant).let { count -> FloatArray(4 * count).also { layer.rain(it, count, seconds, width, height, 1f, slant) } }.toList().chunked(4)

    private fun snow(layer: Layer, seconds: Double, wind: Float = 0f) =
        layer.countOn(width, height, 1f, wind * WIND_ON_SNOW).let { count -> FloatArray(2 * count).also { layer.snow(it, count, seconds, width, height, 1f, wind) } }.toList().chunked(2)

    @Test
    fun `drops fall down along their line`() {
        for (layer in RAIN) for (slant in listOf(-0.35f, 0f, 0.35f)) {
            val before = rain(layer, 50.0, slant)
            val after = rain(layer, 50.01, slant)
            val moved = before.zip(after).filter { (old, new) -> new[3] > old[3] }
            assertTrue("almost all go on, the others begin again", moved.size > 0.9 * before.size)
            for ((old, new) in moved) {
                assertEquals(slant, (new[2] - old[2]) / (new[3] - old[3]), 0.02f)
                assertEquals(slant, (old[2] - old[0]) / (old[3] - old[1]), 0.02f)
                assertEquals(layer.speed * 0.01f, new[3] - old[3], layer.speed * 0.01f * 0.17f)
            }
        }
    }

    @Test
    fun `rain and snow are everywhere on the page, also with wind`() {
        for (time in listOf(0.0, 100.0, 5_000.0)) for (wind in listOf(-1f, 0f, 1f)) {
            val drops = RAIN.flatMap { rain(it, time, wind * 0.35f) }.map { it[2] to it[3] }
            val flakes = SNOW.flatMap { snow(it, time, wind) }.map { it[0] to it[1] }
            for ((what, places, usual) in listOf(Triple("rain", drops, RAIN.sumOf { it.count } / 9), Triple("snow", flakes, SNOW.sumOf { it.count } / 9))) for (column in 0..2) for (row in 0..2) {
                val here = places.count { (x, y) -> x in column * width / 3..(column + 1) * width / 3 && y in row * height / 3..(row + 1) * height / 3 }
                assertTrue("$what at $time s with wind $wind in $column $row: $here", here > usual * 0.6)
            }
        }
    }

    @Test
    fun `also after a day, drops move evenly`() {
        val day = 86_400.0
        val steps = (0..5).map { rain(RAIN.last(), day + it / 60.0) }
        val ways = steps.zipWithNext { old, new -> old.zip(new).map { (a, b) -> b[3] - a[3] } }
        for (drop in 0 until RAIN.last().count) {
            val way = ways.map { it[drop] }.filter { it > 0 }
            assertEquals(way.first(), way.last(), 0.1f)
        }
    }

    @Test
    fun `heavier rain has more drops, a larger page too, and there is an end`() {
        val layer = RAIN.first()
        assertEquals(0, layer.countOn(width, height, 0f))
        assertTrue(layer.countOn(width, height, 0.3f) < layer.countOn(width, height, 0.6f))
        assertEquals(layer.count, layer.countOn(width, height, 1f))
        assertEquals(2 * layer.count, layer.countOn(2 * width, height, 1f))
        assertEquals(4 * layer.count, layer.countOn(5_000f, 5_000f, 1f))
    }

    @Test
    fun `what falls is as calm as possible behind a text, and gets there softly`() {
        val texts = TextPlaces().apply { add(100f, 100f, 200f, 120f) }
        fun at(x: Float, y: Float) = texts.nearness(x, y, x, y, margin = 2f, reach = 18f)
        for ((x, y) in listOf(98f to 110f, 202f to 110f, 150f to 98f, 150f to 122f, 100f to 100f, 150f to 110f)) assertEquals("$x, $y", 1f, at(x, y))
        assertEquals("beyond the reach", 0f, at(220f, 110f))
        assertEquals("far away", 0f, at(150f, 400f))
        val way = (202..221).map { at(it.toFloat(), 110f) }
        assertTrue("without a jump: $way", way.zipWithNext().all { (near, far) -> far <= near && near - far < 0.06f })
    }

    @Test
    fun `a line that only passes behind a text is behind it too`() {
        val texts = TextPlaces().apply { add(100f, 100f, 200f, 120f) }
        assertEquals(1f, texts.nearness(150f, 90f, 152f, 130f, margin = 2f, reach = 18f))
        texts.moveBy(300f)
        assertEquals("the page is swiped away", 0f, texts.nearness(150f, 90f, 152f, 130f, margin = 2f, reach = 18f))
        texts.clear()
        assertEquals("no text at all", 0f, texts.nearness(450f, 90f, 452f, 130f, margin = 2f, reach = 18f))
    }

    @Test
    fun `there can be more texts than expected`() {
        val texts = TextPlaces()
        for (row in 0 until 40) texts.add(0f, 100f * row, 50f, 100f * row + 20)
        texts.add(10f, 10f, 10f, 30f)
        for (row in 0 until 40) assertEquals(1f, texts.nearness(20f, 100f * row + 10, 20f, 100f * row + 10, margin = 2f, reach = 18f))
        assertEquals("a text without a width has no place", 0f, TextPlaces().apply { add(10f, 10f, 10f, 30f) }.nearness(10f, 20f, 10f, 20f, 2f, 18f))
    }

    /** More than three flashes in one second can harm people, see WCAG 2.3.1. */
    @Test
    fun `lightning is rare and never flashes more than three times in a second`() {
        val frames = (0 until 60 * 120).map { lightning(100 + it / 60.0) }
        val starts = frames.zipWithNext().withIndex().filter { (_, pair) -> pair.second > pair.first + 0.05f }.map { it.index }
        assertTrue("there are flashes: ${starts.size}", starts.size in 15..30)
        for (start in starts) assertTrue(starts.count { it in start until start + 60 } <= 3)
        assertTrue(frames.all { it in 0f..1f })
        assertTrue("dark most of the time", frames.count { it == 0f } > 0.85 * frames.size)
    }

    @Test
    fun `a shooting star is rare`() {
        val frames = (0 until 60 * 120).map { shootingStar(it / 60.0) }
        assertTrue(frames.count { it != null } in 200..420)
        assertEquals(frames.mapNotNull { it?.first }.distinct().size, frames.zipWithNext().count { (old, new) -> old == null && new != null } + if (frames.first() != null) 1 else 0)
    }
}
