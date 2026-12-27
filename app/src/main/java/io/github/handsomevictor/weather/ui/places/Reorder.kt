package io.github.handsomevictor.weather.ui.places

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp

/**
 * Lets the user move rows of a list with the finger. The row in the hand is drawn on top of the list, at [top]. Its place
 * in the list is empty meanwhile, and the other rows make room for it.
 *
 * All positions are those of the list: 0 is where its first row starts when nothing is scrolled.
 */
@Stable
class Reorder(private val list: LazyListState, private val haptics: HapticFeedback, private val density: Density) {
    /** The change is only valid for the order in which it was made. As soon as the list has another one, that one counts. */
    private data class Change(val from: List<Long>, val to: List<Long>)

    private var change by mutableStateOf<Change?>(null)
    internal var saved: List<Long> = emptyList()
        set(value) {
            // Otherwise the change would be back as soon as somebody else restores the order from before it.
            if (change?.from != value) change = null
            field = value
        }
    internal var reduceMotion = false
    internal var onMoved: (key: Long, to: Int) -> Unit = { _, _ -> }

    /** The row in the hand, also while it glides into its place. Null when there is none. */
    var moving by mutableStateOf<Long?>(null)
        private set

    /** For drawing only, they change in every frame. */
    var top by mutableFloatStateOf(0f)
        private set

    /** 0 = lies in the list, 1 = in the hand. */
    var lift by mutableFloatStateOf(0f)
        private set
    private var isHeld by mutableStateOf(false)

    /** The keys of the movable rows as they are to be shown. */
    fun order(saved: List<Long>): List<Long> = change?.takeIf { it.from == saved }?.to ?: saved

    fun pickUp(key: Long, feedback: HapticFeedbackType) {
        val row = rows().firstOrNull { it.key == key } ?: return
        haptics.performHapticFeedback(feedback)
        top = row.offset.toFloat()
        lift = if (reduceMotion) 1f else 0f
        isHeld = true
        moving = key
    }

    fun moveBy(distance: Float) {
        if (!isHeld) return
        top += distance
        makeRoom()
    }

    fun letGo() {
        val key = moving ?: return
        if (!isHeld) return
        isHeld = false
        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
        val order = order(saved)
        if (order != saved) onMoved(key, order.indexOf(key))
        if (reduceMotion) moving = null
    }

    /** Runs as long as a row is in the hand or on the way into its place. */
    internal suspend fun follow() {
        while (moving != null) {
            snapshotFlow { isBusy() }.first { it }
            var before = withFrameNanos { it }
            while (moving != null && isBusy()) {
                val now = withFrameNanos { it }
                val seconds = (now - before) / 1e9f
                before = now
                val part = if (reduceMotion) 1f else 1 - exp(-seconds / QUICK_SECONDS)
                val goal = if (isHeld) 1f else 0f
                lift = if (abs(goal - lift) < 0.01f) goal else lift + (goal - lift) * part
                if (isHeld) scrollAtTheEdge(seconds) else glide(part)
            }
        }
    }

    /** Something moves without the finger. When it holds still in the middle of the list, no frames are needed. */
    private fun isBusy(): Boolean = !isHeld || lift < 1f || ownRow() == null || pace() != 0f

    private fun glide(part: Float) {
        val place = ownRow()?.offset
        if (place != null) top += (place - top) * part
        if (place == null || abs(place - top) < 0.5f && lift == 0f) moving = null
    }

    private suspend fun scrollAtTheEdge(seconds: Float) {
        // The finger is lost when its row leaves the screen, because the list throws the row away.
        if (ownRow() == null) return letGo()
        if (list.scrollBy(pace() * with(density) { SPEED.toPx() } * seconds) != 0f) makeRoom()
    }

    /** At the upper and the lower edge the list goes on by itself, faster the nearer the row is to the edge. As a part of [SPEED]. */
    private fun pace(): Float {
        val size = ownRow()?.size ?: return 0f
        val edge = with(density) { EDGE.toPx() }
        val info = list.layoutInfo
        val above = info.viewportStartOffset + edge - top
        val below = top + size - (info.viewportEndOffset - edge)
        return when {
            above > 0 && list.canScrollBackward -> -(above / edge).coerceAtMost(1f)
            below > 0 && list.canScrollForward -> (below / edge).coerceAtMost(1f)
            else -> 0f
        }
    }

    private fun ownRow(): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == moving }

    /**
     * Changes places with the last row below, or the first one above, whose middle the edge of the row in the hand has
     * passed. Safe to be called twice before the list is laid out again: the second time changes nothing.
     */
    private fun makeRoom() {
        val order = order(saved)
        val rows = rows()
        val own = rows.firstOrNull { it.key == moving } ?: return
        top = top.coerceIn(rows.limits(order, own))
        val below = rows.lastOrNull { it.offset > own.offset && top + own.size > it.middle }
        val above = rows.firstOrNull { it.offset < own.offset && top < it.middle }
        val other = below ?: above ?: return
        val new = order.toMutableList()
        new -= own.key as Long
        new.add(new.indexOf(other.key as Long) + (if (below != null) 1 else 0), own.key as Long)
        if (new == order) return
        // The list holds on to its first visible row, and would follow it to its new place.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        change = Change(saved, new)
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** The row in the hand stops at the first and at the last place. */
    private fun List<LazyListItemInfo>.limits(order: List<Long>, own: LazyListItemInfo): ClosedFloatingPointRange<Float> {
        val first = first().takeIf { it.key == order.first() }?.offset?.toFloat()
        val last = last().takeIf { it.key == order.last() }?.let { (it.offset + it.size - own.size).toFloat() }
        val from = first ?: Float.NEGATIVE_INFINITY
        return from..(last ?: Float.POSITIVE_INFINITY).coerceAtLeast(from)
    }

    /** The movable rows on the screen. */
    private fun rows(): List<LazyListItemInfo> {
        val movable = order(saved).toSet()
        return list.layoutInfo.visibleItemsInfo.filter { it.key in movable }
    }

    private val LazyListItemInfo.middle get() = offset + size / 2f

    private companion object {
        /** So fast that a row is in its place after a fifth of a second. */
        const val QUICK_SECONDS = 0.045f
        val EDGE = 56.dp

        /** In one second. */
        val SPEED = 700.dp
    }
}

/**
 * @param saved the keys of the movable rows in their saved order.
 * @param onMoved the user has let go of a row at another position among the movable ones.
 */
@Composable
fun rememberReorder(list: LazyListState, saved: List<Long>, onMoved: (key: Long, to: Int) -> Unit): Reorder {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val currentOnMoved by rememberUpdatedState(onMoved)
    val reorder = remember(list, haptics, density) { Reorder(list, haptics, density).apply { this.onMoved = { key, to -> currentOnMoved(key, to) } } }
    SideEffect {
        reorder.saved = saved
        reorder.reduceMotion = reduceMotion
    }
    LaunchedEffect(reorder, reorder.moving) { reorder.follow() }
    return reorder
}

/** The handle of a row: it moves at once. */
fun Modifier.dragHandle(reorder: Reorder, key: Long): Modifier = pointerInput(Unit) {
    // Its touches are not for the row: a finger that rests here would start a long press there, too, and one of the two would lose.
    awaitEachGesture { awaitFirstDown().consume() }
}.pointerInput(reorder, key) {
    detectVerticalDragGestures(
        onDragStart = { reorder.pickUp(key, HapticFeedbackType.SegmentTick) },
        onDragEnd = reorder::letGo,
        onDragCancel = reorder::letGo,
    ) { change, distance ->
        change.consume()
        reorder.moveBy(distance)
    }
}

/** The row itself: it moves after a long press. Belongs behind the modifier for a tap, so that letting go does not count as one. */
fun Modifier.dragAfterLongPress(reorder: Reorder, key: Long): Modifier = pointerInput(reorder, key) {
    awaitEachGesture {
        // Not one that the handle has taken. That is the difference to detectDragGesturesAfterLongPress.
        val down = awaitFirstDown()
        if (awaitLongPressOrCancellation(down.id) == null) return@awaitEachGesture
        reorder.pickUp(key, HapticFeedbackType.LongPress)
        try {
            drag(down.id) { change ->
                reorder.moveBy(change.positionChange().y)
                change.consume()
            }
            // Letting go is not a tap.
            currentEvent.changes.forEach { if (it.changedToUp()) it.consume() }
        } finally {
            reorder.letGo()
        }
    }
}
