package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/**
 * A screen that draws a frame when the test asks for it.
 *
 * @param speed 0 is a phone with removed animations.
 */
internal class Frames(speed: Float = 1f) {
    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val scale = object : MotionDurationScale {
        override val scaleFactor = speed
    }
    val scope = CoroutineScope(UnconfinedTestDispatcher(scheduler) + clock + scale)

    /** In nanoseconds. */
    var time = 1_000_000_000L
        private set

    fun draw() {
        scheduler.advanceTimeBy(MILLIS)
        time += MILLIS * 1_000_000
        clock.sendFrame(time)
    }

    /** Returns the number of frames until something has ended. It must end after 20 seconds. */
    fun drawWhile(isRunning: () -> Boolean): Int {
        var count = 0
        while (isRunning()) {
            draw()
            check(++count < 20_000 / MILLIS) { "It does not end" }
        }
        return count
    }

    companion object {
        const val MILLIS = 16L
    }
}
