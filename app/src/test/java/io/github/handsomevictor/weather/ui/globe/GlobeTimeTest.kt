package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.spring
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class GlobeTimeTest {
    private val run = Instant.parse("2026-12-23T12:00:00Z")
    private val frames = Frames()

    private fun pictures(count: Int, start: Instant = run) =
        GlobePictures(GlobeScale(0.0, 1.0, false), List(count) { GlobeFrame(start + Duration.ofHours(3L * it), "$it") })

    private fun time(frames: Frames = this.frames, chosen: Double? = null) =
        GlobeTime(frames.scope, spring(), chosen).apply { show(pictures(17), 3) }

    private fun GlobeTime.moment() = Instant.ofEpochSecond(seconds.toLong())

    @Test
    fun `it starts with now and follows it`() {
        val time = time()
        assertEquals(3, time.step)
        assertTrue(time.isNow)
        time.show(pictures(17), 4)
        assertEquals(4, time.step)
    }

    @Test
    fun `a finger can stop anywhere, and then the nearest picture comes`() {
        val time = time()
        time.drag(5.0)
        time.drag(6.7)
        assertEquals(6.7, time.position, 1e-6)
        assertTrue(time.isDragged)
        assertFalse(time.isNow)
        // A new forecast does not take the slider out of the hand.
        time.show(pictures(17), 4)
        assertEquals(6.7, time.position, 1e-6)
        time.settle()
        assertFalse(time.isDragged)
        val positions = mutableListOf(time.position)
        repeat(60) { frames.draw(); positions += time.position }
        assertEquals(7.0, time.position)
        assertTrue(positions.zipWithNext().all { (a, b) -> b - a < 0.2 }, "smooth: $positions")
        time.drag(99.0)
        assertEquals(16.0, time.position)
    }

    @Test
    fun `the chosen moment stays when the layer or the forecast changes`() {
        val time = time(chosen = (run + Duration.ofHours(12)).epochSecond.toDouble())
        assertFalse(time.isNow)
        assertEquals(4, time.step)
        time.show(pictures(16), 3)
        assertEquals(run + Duration.ofHours(12), time.moment())
        time.show(pictures(17, start = run + Duration.ofHours(6)), 1)
        assertEquals(run + Duration.ofHours(12), time.moment())
        assertEquals(2, time.step)
        // What is over is not there any more.
        time.show(pictures(17, start = run + Duration.ofHours(24)), 0)
        assertEquals(run + Duration.ofHours(24), time.moment())
    }

    @Test
    fun `back to now follows the time again`() {
        val time = time()
        time.goTo(9)
        repeat(100) { frames.draw() }
        assertEquals(9.0, time.position)
        assertFalse(time.isNow)
        time.goTo(3, isNow = true)
        repeat(100) { frames.draw() }
        assertEquals(3.0, time.position)
        assertTrue(time.isNow)
    }

    @Test
    fun `it runs evenly to the end and stops there`() {
        val time = time()
        time.play(isSmooth = true) { true }
        assertTrue(time.isPlaying)
        val positions = mutableListOf(time.position)
        val count = frames.drawWhile { time.isPlaying.also { positions += time.position } }
        assertEquals(16.0, time.position)
        // 13 steps.
        assertEquals(13 * 0.7, count * Frames.MILLIS / 1000.0, 0.1)
        val steps = positions.zipWithNext { a, b -> b - a }
        assertTrue(steps.max() < 0.03, "${steps.max()}")
        assertTrue(steps.min() >= 0)

        time.play(isSmooth = true) { true }
        assertEquals(0.0, time.position, 1e-6)
        assertFalse(time.isNow)
        time.pause()
        assertFalse(time.isPlaying)
    }

    @Test
    fun `it waits for a picture that is not there yet`() {
        val there = mutableSetOf("3", "4", "5")
        val time = time()
        time.play(isSmooth = true) { it.file in there }
        repeat(200) { frames.draw() }
        assertEquals(5.0, time.position, 1e-6)
        assertTrue(time.isPlaying)
        there += "6"
        repeat(20) { frames.draw() }
        assertTrue(time.position in 5.1..5.9, "it does not jump: ${time.position}")
        // The finger is stronger.
        time.drag(1.0)
        assertFalse(time.isPlaying)
        repeat(20) { frames.draw() }
        assertEquals(1.0, time.position, 1e-6)
    }

    @Test
    fun `with removed animations one picture follows the other`() {
        val still = Frames(speed = 0f)
        val there = mutableSetOf("4", "5")
        val time = time(still)
        time.play(isSmooth = false) { it.file in there }
        val seen = mutableListOf<Double>()
        repeat(200) { still.draw(); seen += time.position }
        assertEquals(listOf(3.0, 4.0, 5.0), seen.distinct())
        there += (6..16).map { "$it" }
        still.drawWhile { time.isPlaying.also { seen += time.position } }
        assertEquals((3..16).map { it.toDouble() }, seen.distinct())
        time.goTo(2)
        still.draw()
        assertEquals(2.0, time.position)
    }

    @Test
    fun `without a forecast there is nothing to move`() {
        val time = GlobeTime(frames.scope, spring())
        time.drag(3.0)
        time.settle()
        time.play(isSmooth = true) { true }
        repeat(5) { frames.draw() }
        assertEquals(0, time.step)
        assertFalse(time.isPlaying)
    }
}
