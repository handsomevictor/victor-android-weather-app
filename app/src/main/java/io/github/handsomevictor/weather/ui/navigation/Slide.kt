package io.github.handsomevictor.weather.ui.navigation

import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * How far a page is pushed to the side, in widths of the page: 0 is its place, 1 is out on the right, -1 is out on the left.
 *
 * One value for the finger and for the springs. So a page that is let go keeps the speed that it has, and a page that is still moving
 * can be caught. Read [value] only while drawing: it changes with every frame.
 *
 * With "Remove animations" Compose ends every spring at once. Then the page is exactly where the finger is, and it jumps when it is let go.
 *
 * @param untilReady nothing moves before this has returned. Every move waits for it, so they stay in their order.
 */
@Stable
internal class Slide(private val scope: CoroutineScope, start: Float = 0f, private val untilReady: suspend () -> Unit = {}) {
    private val shift = Animatable(start)

    val value: Float get() = shift.value

    /** The spring only takes away the trembling. The page is about 20 ms behind the finger, the picture of Android would be 50 ms. */
    fun follow(target: Float) = launch {
        shift.updateBounds(-1f, 1f)
        shift.animateTo(target.coerceIn(-1f, 1f), FOLLOW)
    }

    /** Back into its place, without a swing to the other side. */
    fun comeBack(onEnd: () -> Unit = {}) = launch {
        if (value >= 0) shift.updateBounds(0f, 1f) else shift.updateBounds(-1f, 0f)
        shift.animateTo(0f, SETTLE)
        onEnd()
    }

    /** @param side 1 for the right, -1 for the left. */
    fun leave(side: Float, onEnd: () -> Unit = {}) = launch {
        // The spring aims at a point beyond the edge, and ends at the edge. Otherwise the last pixels would take very long.
        shift.updateBounds(-1f, 1f)
        shift.animateTo(side * BEYOND, SETTLE)
        onEnd()
    }

    /** At once, for a page that nobody sees. */
    fun reset() = launch { shift.snapTo(0f) }

    /** Every call ends the one before, and takes over its speed. [onEnd][leave] is only called by the last one. */
    private fun launch(move: suspend () -> Unit) {
        scope.launch {
            untilReady()
            move()
        }
    }

    private companion object {
        val FOLLOW = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessHigh, visibilityThreshold = 0.0005f)

        /** From a standstill, a page is out after 200 ms. A new one is in its place after 300 ms: it arrives slowly. */
        val SETTLE = spring(Spring.DampingRatioNoBouncy, stiffness = 400f, visibilityThreshold = 0.001f)
        const val BEYOND = 1.1f
    }
}

/** A thin line where a page that is moved away ends. In the dark theme the page below has the same colour. */
internal fun Modifier.edge(slide: Slide, color: Color) = drawBehind {
    val line = 1.dp.toPx()
    val left = if (slide.value > 0) -line else size.width
    // Not when it is out: the line would stay on the screen as the last thing of the page.
    val way = abs(slide.value)
    if (way > 0f && way < 1f) drawRect(color, Offset(left, 0f), Size(line, size.height))
}

/** The side where new pages come from, and where they go: the right one, or the left one in languages that are written from right to left. */
internal val LayoutDirection.endSide: Float get() = if (this == LayoutDirection.Ltr) 1f else -1f

/**
 * From which edge of the screen a finger goes back on Android 13, which does not say it. But the app gets the beginning of every touch, until
 * Android takes the touch away for the gesture. So a touch that has not ended, as far as the app knows, is that gesture.
 */
internal class BackEdge {
    private var side = 0f
    private var isAtEdge = false
    private var validUntil = 0L

    /** For every touch on the window, before anything in the window gets it. */
    fun onTouch(event: MotionEvent, width: Int) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            side = if (event.x < width / 2f) 1f else -1f
            isAtEdge = minOf(event.x, width - event.x) < width * EDGE
        }
        validUntil = event.eventTime + when {
            event.actionMasked != MotionEvent.ACTION_UP -> LONGEST_GESTURE_MILLIS
            // A very fast finger is gone before Android takes the touch away.
            isAtEdge -> FAST_GESTURE_MILLIS
            else -> 0
        }
    }

    /** The side where the page goes, or null when no finger goes back. Nobody says when a gesture was given up, so it only counts for a while. */
    fun side(now: Long = SystemClock.uptimeMillis()): Float? = side.takeIf { now < validUntil }

    private companion object {
        /** A part of the width. */
        const val EDGE = 0.1f

        /** From the moment when Android takes the touch away until the finger lets go. */
        const val LONGEST_GESTURE_MILLIS = 3_000L
        const val FAST_GESTURE_MILLIS = 500L
    }
}

/** Null where Android itself says how a finger goes back: from version 14 on. */
internal val LocalBackEdge = staticCompositionLocalOf<BackEdge?> { null }

/**
 * Going back with a finger, or with a button of Android. The page goes to the side to which the finger moves.
 *
 * @param width of the page, in pixels.
 * @param onStart a finger begins to move. What it moves is the result, or null when nothing can move.
 * @param onBack with the side where the page goes. Without a finger it is the side where pages come from.
 */
@Composable
internal fun BackSwipe(enabled: Boolean, width: () -> Int, onStart: () -> Slide?, onCancel: () -> Unit, onBack: (side: Float) -> Unit) {
    val scope = rememberCoroutineScope()
    val endSide = LocalLayoutDirection.current.endSide
    val edge = LocalBackEdge.current
    val start by rememberUpdatedState(onStart)
    val cancel by rememberUpdatedState(onCancel)
    val back by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled) { events ->
        var side = endSide
        var first: BackEventCompat? = null
        try {
            var slide: Slide? = null
            // The page can still be on its way from the last move.
            var from = 0f
            events.collect { event ->
                val begin = first ?: event.also {
                    first = it
                    slide = start()
                    from = slide?.value ?: 0f
                    side = it.side ?: endSide
                }
                slide?.follow(from + side * event.wayFrom(begin, width()))
            }
        } catch (stopped: CancellationException) {
            // This coroutine has ended, but the page has to go back.
            scope.launch { cancel() }
            throw stopped
        }
        if (first == null) side = edge?.side() ?: endSide
        back(side)
    }
}

/** Null when a button is held down instead: it is not at a side. */
private val BackEventCompat.side: Float?
    get() = when (swipeEdge) {
        BackEventCompat.EDGE_LEFT -> 1f
        BackEventCompat.EDGE_RIGHT -> -1f
        else -> null
    }

/** The way of the finger from the edge into the screen, in widths of the page. [BackEventCompat.progress] says it too, but later: Android smooths it. */
private fun BackEventCompat.wayFrom(first: BackEventCompat, width: Int): Float {
    val side = side
    val way = if (side == null || width == 0) progress else (touchX - first.touchX) * side / width
    // A button has no place on the screen.
    return max(0f, if (way.isNaN()) progress else way)
}
