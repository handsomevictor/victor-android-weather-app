package io.github.handsomevictor.weather.ui.components

import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmoothFlingTest {
    private val decay = exponentialDecay<Float>()

    /**
     * Flings and returns how far each frame moved, and the velocity that was left.
     *
     * @param end the page can move this far.
     * @param wait milliseconds from the release to the first frame, by the clock.
     */
    private fun fling(velocity: Float, wait: Long, end: Float = Float.MAX_VALUE, frame: Long = 16): Pair<List<Float>, Float> {
        val steps = mutableListOf<Float>()
        var left = 0f
        runTest {
            // The time of the frames is behind the clock, as on a real phone.
            var clock = 5_000L
            val frames = BroadcastFrameClock()
            var position = 0f
            val page = object : ScrollScope {
                override fun scrollBy(pixels: Float): Float {
                    val moved = pixels.coerceAtMost(end - position)
                    position += moved
                    steps += moved
                    return moved
                }
            }
            val result = async {
                withContext(frames) { with(SmoothFling(decay) { clock * 1_000_000 }) { page.performFling(velocity) } }
            }
            runCurrent()
            clock += wait
            while (result.isActive) {
                frames.sendFrame((clock - 18) * 1_000_000)
                clock += frame
                runCurrent()
            }
            left = result.await()
        }
        return steps to left
    }

    @Test
    fun `the page goes on in the first frame after the finger has left`() {
        val (steps, _) = fling(velocity = 2_500f, wait = 16)
        // 2500 pixels per second are 40 in 16 milliseconds.
        assertTrue(steps[0] in 35f..40f, "$steps")
        assertTrue(steps.zipWithNext().all { (a, b) -> b <= a }, "it only gets slower: $steps")
        assertEquals(fling(2_500f, wait = 0).first.sum(), steps.sum(), 1f, "it ends at the same place")
    }

    @Test
    fun `a busy phone makes no jump`() {
        assertTrue(fling(2_500f, wait = 300).first[0] <= 50f)
    }

    @Test
    fun `the velocity that the end of the page leaves over is given back`() {
        val (steps, left) = fling(velocity = 2_500f, wait = 16, end = 100f)
        assertEquals(100f, steps.sum(), 0.01f)
        assertTrue(left > 1_000f, "$left")
        assertEquals(0.5f to 0, fling(0.5f, wait = 16).let { it.second to it.first.size })
    }
}
