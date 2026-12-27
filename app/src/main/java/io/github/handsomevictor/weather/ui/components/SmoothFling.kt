package io.github.handsomevictor.weather.ui.components

import androidx.compose.animation.core.DecayAnimation
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs

/**
 * The normal fling of Android, but it goes on in the frame after the finger has left. That of Compose
 * begins there with a distance of zero: the page stands still for one frame in the middle of the movement.
 */
@Composable
fun rememberSmoothFling(): FlingBehavior {
    val decay = rememberSplineBasedDecay<Float>()
    return remember(decay) { SmoothFling(decay) }
}

internal class SmoothFling(private val decay: DecayAnimationSpec<Float>, private val now: () -> Long = System::nanoTime) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (abs(initialVelocity) <= 1f) return initialVelocity
        val fling = DecayAnimation(decay, Float.VectorConverter, 0f, initialVelocity)
        val released = now()
        var start: Long? = null
        var position = 0f
        var velocity = initialVelocity
        var isMoving = true
        while (isMoving) {
            withFrameNanos { frame ->
                // The time of a frame can be behind the clock, so the time since the release is measured by the
                // clock. Not more than one long frame, so that nothing jumps when the phone is busy.
                val from = start ?: (frame - (now() - released).coerceIn(0, LONGEST_START)).also { start = it }
                val next = fling.getValueFromNanos(frame - from)
                val step = next - position
                val scrolled = scrollBy(step)
                position = next
                velocity = fling.getVelocityVectorFromNanos(frame - from).value
                // The end of the page takes less than it is given.
                isMoving = abs(step - scrolled) <= 0.5f && !fling.isFinishedFromNanos(frame - from)
            }
        }
        return velocity
    }

    private companion object {
        const val LONGEST_START = 20_000_000L
    }
}
