package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The moment that the globe shows. It is a time and not the number of a picture, so it stays the same when the layer or the forecast
 * changes. Between two pictures it moves smoothly, and only drawing reads it then.
 *
 * @param chosen what the user has chosen earlier, in seconds since 1970.
 */
@Stable
internal class GlobeTime(private val scope: CoroutineScope, private val spring: AnimationSpec<Float>, chosen: Double? = null) {
    /** Of the layer on the screen. Null as long as there is no forecast. */
    var pictures by mutableStateOf<GlobePictures?>(null)
        private set

    /** Since 1970. */
    var seconds by mutableDoubleStateOf(chosen ?: 0.0)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    /** The user has not chosen a time yet, or has gone back to now. */
    var isNow by mutableStateOf(chosen == null)
        private set

    /** A finger moves the slider. Where it stops is not known yet. */
    var isDragged by mutableStateOf(false)
        private set

    private var movement: Job? = null

    /** Where the time is in the row of pictures, for example 2.5. */
    val position: Double get() = pictures?.positionAt(seconds) ?: 0.0

    /** The picture that is nearest. It changes seldom, so texts can follow it. */
    val step: Int by derivedStateOf { position.roundToInt() }
    val lastStep: Int get() = pictures?.frames?.lastIndex ?: 0

    /** After a change of the layer or the forecast. [now] is the picture for this moment. */
    fun show(new: GlobePictures, now: Int) {
        val isMoving = isDragged || movement?.isActive == true
        pictures = new
        when {
            isNow -> seconds = new.secondsAt(now.toDouble())
            // The new pictures can end earlier.
            !isMoving -> seconds = new.secondsAt(new.positionAt(seconds).roundToInt().toDouble())
        }
    }

    fun drag(position: Double) {
        pause()
        isNow = false
        isDragged = true
        seconds = secondsAt(position.coerceIn(0.0, lastStep.toDouble()))
    }

    /** The finger has left. There is a picture for every step, but not in between. */
    fun settle() = goTo(step)

    /** @param isNow [step] is the picture for this moment, and stays it while the time goes on. */
    fun goTo(step: Int, isNow: Boolean = false) {
        pause()
        isDragged = false
        val target = step.coerceIn(0, lastStep)
        val start = position
        this.isNow = isNow
        run {
            animate(start.toFloat(), target.toFloat(), animationSpec = spring) { value, _ -> seconds = secondsAt(value.toDouble()) }
            seconds = secondsAt(target.toDouble())
        }
    }

    /**
     * Runs to the end. At the end it starts again from [now]. It waits when the next picture is not there yet.
     *
     * @param isSmooth with removed animations, one picture follows the other without a transition.
     */
    fun play(isSmooth: Boolean, now: Int = 0, canShow: (GlobeFrame) -> Boolean) {
        pause()
        isNow = false
        if (step >= lastStep) seconds = secondsAt(if (now < lastStep) now.toDouble() else 0.0)
        isPlaying = true
        fun isReady(step: Int) = pictures?.frames?.getOrNull(step)?.let(canShow) == true
        run { if (isSmooth) runSmoothly(::isReady) else runInSteps(::isReady) }
    }

    fun pause() {
        movement?.cancel()
        movement = null
        isPlaying = false
    }

    private suspend fun runSmoothly(isReady: (Int) -> Boolean) {
        var last = withFrameNanos { it }
        while (position < lastStep) {
            withFrameNanos { frame ->
                val start = floor(position + ROUNDING).toInt()
                val end = (start + 1..start + 2).takeWhile { isReady(it) }.lastOrNull() ?: start
                seconds = secondsAt(min(position + (frame - last) / 1e9 / SECONDS_PER_STEP, end.toDouble()))
                last = frame
            }
        }
    }

    private suspend fun runInSteps(isReady: (Int) -> Boolean) {
        while (step < lastStep) {
            delay(MILLIS_PER_JUMP)
            if (isReady(step + 1)) seconds = secondsAt(step + 1.0)
        }
    }

    private fun secondsAt(position: Double) = pictures?.secondsAt(position) ?: seconds

    private fun run(move: suspend () -> Unit) {
        movement?.cancel()
        movement = scope.launch {
            move()
            isPlaying = false
        }
    }

    private companion object {
        /** 48 hours take about 11 seconds. */
        const val SECONDS_PER_STEP = 0.7
        const val MILLIS_PER_JUMP = 900L

        /** The way from a time to a position and back is not exact in the last digit. */
        const val ROUNDING = 1e-6
    }
}
