package io.github.handsomevictor.weather.ui.globe

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastForEach
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal interface GlobeTaps {
    /** At once, so that the finger gets an answer. It can still become a double tap. */
    fun onTouched(at: Offset)

    /** It was the first half of a double tap. */
    fun onTouchedByMistake()

    /** Now it is certain that there is no second tap. */
    fun onChosen(at: Offset)
}

/**
 * One finger turns the globe, two fingers zoom and turn it, a double tap zooms in, and a tap chooses a place. A touch stops the globe.
 * That touch chooses nothing, because the finger wanted to catch it.
 */
internal suspend fun PointerInputScope.detectGlobeGestures(motion: GlobeMotion, taps: GlobeTaps) = coroutineScope {
    var firstTap: PointerInputChange? = null
    var choosing: Job? = null
    awaitEachGesture {
        val down = awaitFirstDown()
        val wasMoving = motion.stop()
        val earlier = firstTap?.takeIf { choosing?.isActive == true && (it.position - down.position).getDistance() < NEAR.toPx() }
        if (choosing?.isActive == true) {
            choosing?.cancel()
            taps.onTouchedByMistake()
        }
        firstTap = null

        val gesture = GlobeGesture(motion, viewConfiguration.touchSlop)
        val up = with(gesture) { follow(down) }
        val isShort = up != null && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
        val isTap = isShort && !gesture.hasMoved && !wasMoving
        when {
            !isTap -> motion.release(gesture.position, gesture.velocity(up, viewConfiguration.maximumFlingVelocity, SLOWEST_FLING.toPx()))
            earlier != null -> motion.zoomIn(up.position)
            else -> {
                firstTap = up
                taps.onTouched(up.position)
                choosing = launch {
                    delay(viewConfiguration.doubleTapTimeoutMillis)
                    taps.onChosen(up.position)
                }
            }
        }
    }
}

/** From the first finger that comes down to the last one that leaves. */
private class GlobeGesture(private val motion: GlobeMotion, private val touchSlop: Float) {
    var hasMoved = false
        private set

    /** Where the fingers were the last time, for what happens after they have left. */
    var position = Offset.Zero
        private set
    private var finger: PointerId? = null
    private var tracker = VelocityTracker()
    private var twist = 0f
    private var isTwisting = false
    private var pinchedUntil: Long? = null
    private var jumpVelocity: Velocity? = null

    /** Returns the last finger that has left. Null when the system has taken the gesture away. */
    suspend fun AwaitPointerEventScope.follow(down: PointerInputChange): PointerInputChange? {
        position = down.position
        startWith(down)
        var last = down
        do {
            val event = awaitPointerEvent()
            if (event.changes.fastAny { it.isConsumed }) return null
            val pressed = event.changes.fastFilter { it.pressed }
            when (pressed.size) {
                0 -> {
                    last = event.changes.first()
                    if (!hasMoved) jump(down, last)
                }
                1 -> drag(pressed.first(), down)
                else -> pinch(event, pressed)
            }
        } while (pressed.isNotEmpty())
        return last
    }

    fun velocity(up: PointerInputChange?, fastest: Float, slowest: Float): Velocity {
        // Two fingers never leave at the same moment. What the second one does in between is not a wish to turn the globe.
        val isAfterPinch = pinchedUntil?.let { up != null && up.uptimeMillis - it < AFTER_PINCH } ?: false
        if (up == null || !hasMoved || isAfterPinch) return Velocity.Zero
        tracker.addPointerInputChange(up)
        val velocity = jumpVelocity?.run { Velocity(x.coerceIn(-fastest, fastest), y.coerceIn(-fastest, fastest)) }
            ?: tracker.calculateVelocity(Velocity(fastest, fastest))
        return if (Offset(velocity.x, velocity.y).getDistance() < slowest) Velocity.Zero else velocity
    }

    private fun startWith(change: PointerInputChange) {
        finger = change.id
        tracker = VelocityTracker()
        tracker.addPointerInputChange(change)
    }

    private fun drag(change: PointerInputChange, down: PointerInputChange) {
        // Another finger than before: the globe must not jump to it.
        if (change.id != finger) return startWith(change)
        tracker.addPointerInputChange(change)
        if (hasMoved) {
            motion.drag(change.previousPosition, change.position)
        } else if ((change.position - down.position).getDistance() > touchSlop) {
            // From here on, the place under the finger stays under it.
            hasMoved = true
        }
        if (hasMoved) change.consume()
        position = change.position
    }

    /** A phone that is very busy can report only the beginning and the end of a quick movement. That is no tap. */
    private fun jump(down: PointerInputChange, up: PointerInputChange) {
        val way = up.position - down.position
        if (up.id != down.id || way.getDistance() <= touchSlop) return
        hasMoved = true
        motion.drag(down.position, up.position)
        position = up.position
        val seconds = (up.uptimeMillis - down.uptimeMillis).coerceAtLeast(1) / 1_000f
        jumpVelocity = Velocity(way.x / seconds, way.y / seconds)
    }

    private fun pinch(event: PointerEvent, pressed: List<PointerInputChange>) {
        hasMoved = true
        finger = null
        pinchedUntil = pressed.first().uptimeMillis
        val from = event.calculateCentroid(useCurrent = false)
        val to = event.calculateCentroid(useCurrent = true)
        // Unspecified while a finger is new.
        if (from != Offset.Unspecified && to != Offset.Unspecified) {
            // Fingers that only zoom turn a little, too. The globe starts to turn when they clearly want it, without a jump.
            val turned = event.calculateRotation()
            if (!isTwisting) {
                twist += turned
                isTwisting = abs(twist) > TWIST
            }
            motion.pinch(from, to, event.calculateZoom(), if (isTwisting) turned else 0f)
            position = to
        }
        pressed.fastForEach { it.consume() }
    }

    private companion object {
        /** In degrees. */
        const val TWIST = 12f

        /** In milliseconds. */
        const val AFTER_PINCH = 150
    }
}

/** Two taps that are further apart belong to two places. */
private val NEAR = 60.dp

/** Per second. A finger that is slower wants the globe to stay where it is. */
private val SLOWEST_FLING = 50.dp
