package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Where the finger is on a chart. Read it only while drawing: it changes in every frame. */
@Stable
internal class Finger(private val scope: CoroutineScope, private val fade: FiniteAnimationSpec<Float>, private val reduceMotion: Boolean) {
    /** From the left edge of the chart, in pixels. Stays when the finger has left, so that the line can fade out. */
    var x by mutableFloatStateOf(0f)
        private set
    private var isDown by mutableStateOf(false)
    private val visible = Animatable(0f)

    /** From 0 without a finger to 1. */
    val alpha: Float get() = if (reduceMotion) (if (isDown) 1f else 0f) else visible.value

    fun move(x: Float) {
        this.x = x
        if (!isDown) show(true)
    }

    fun leave() {
        if (isDown) show(false)
    }

    private fun show(show: Boolean) {
        isDown = show
        if (!reduceMotion) scope.launch { visible.animateTo(if (show) 1f else 0f, fade) }
    }
}

@Composable
internal fun rememberFinger(): Finger {
    val scope = rememberCoroutineScope()
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val reduceMotion = LocalReduceMotion.current
    return remember(scope, fade, reduceMotion) { Finger(scope, fade, reduceMotion) }
}

/**
 * Lets [finger] follow a real one. A finger that goes sideways has its line at once, and one that rests has it
 * after a moment. A finger that goes up or down first scrolls the page, and the values do not even flash. As soon
 * as it has gone sideways, or has rested for a while, it belongs to the chart until it leaves.
 *
 * @param onTap a short touch without a movement. Gets its distance from the left edge in pixels.
 */
internal suspend fun PointerInputScope.follow(finger: Finger, onTap: (Float) -> Unit) = awaitEachGesture {
    // A finger that stops the moving page does not mean the chart. That one is consumed.
    val down = awaitFirstDown()
    val slop = viewConfiguration.touchSlop
    var isShown = false
    var isOurs = false
    var isTap = false
    var x = down.position.x
    var now = down.uptimeMillis
    try {
        while (true) {
            val rested = down.uptimeMillis + if (isShown) viewConfiguration.longPressTimeoutMillis else SHOW_AFTER_MILLIS
            val event = if (isOurs) awaitPointerEvent() else withTimeoutOrNull((rested - now).coerceAtLeast(1)) { awaitPointerEvent() }
            if (event == null) {
                now = rested
                isOurs = isShown
                isShown = true
                finger.move(x)
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            now = change.uptimeMillis
            x = change.position.x
            if (change.changedToUpIgnoreConsumed()) {
                // A quick swipe can come as nothing but its start and its end.
                isTap = !isOurs && !change.isConsumed && (change.position - down.position).getDistance() <= slop
                change.consume()
                break
            }
            if (!isOurs) {
                if (change.isConsumed) break
                val sideways = abs(change.position.x - down.position.x)
                val upright = abs(change.position.y - down.position.y)
                if (upright > slop && upright >= sideways) break
                isOurs = sideways > slop
                if (sideways > slop / 4 && sideways > upright) isShown = true
            }
            if (isOurs) change.consume()
            if (isShown) finger.move(x)
        }
    } finally {
        finger.leave()
    }
    if (isTap) onTap(down.position.x)
}

/** Android waits as long before it shows that something in a list is pressed. */
private const val SHOW_AFTER_MILLIS = 100L
