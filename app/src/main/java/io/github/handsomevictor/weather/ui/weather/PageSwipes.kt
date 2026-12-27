package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.scrollableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.handsomevictor.weather.ui.components.scrollsAloneAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Swipes from page to page, in the place of the ones of [HorizontalPager], which then needs `userScrollEnabled = false` and
 * [NoNestedSwipes]. Everything is as there, except for one rule: while its page moves, HorizontalPager takes every finger that comes down, and
 * the content of the page never hears of it. Here a finger on the chart belongs to the chart at every moment.
 */
@Composable
internal fun Modifier.swipesPages(pager: PagerState, isEnabled: Boolean): Modifier {
    val scope = rememberCoroutineScope()
    val pages = remember(pager) { TouchedPages(pager) }
    val snap = PagerDefaults.flingBehavior(pager)
    val fling = remember(pages, snap) { ExactSnap(pages, snap) }
    val actions = if (isEnabled) Modifier.turnsPages(pager, scope) else Modifier
    return this then actions then TouchElement(pages) then
        Modifier.scrollableArea(
            pages, Orientation.Horizontal, isEnabled, flingBehavior = fling, bringIntoViewSpec = PagerDefaults.bringIntoViewSpec(pager),
        )
}

/** The chart must not move the pages when they are still on their way. */
internal object NoNestedSwipes : NestedScrollConnection

/** For a screen reader. */
private fun Modifier.turnsPages(pager: PagerState, scope: CoroutineScope) = semantics {
    fun turn(by: Int, isPossible: Boolean): Boolean {
        if (isPossible) scope.launch { pager.animateScrollToPage(pager.currentPage + by) }
        return isPossible
    }
    pageLeft { turn(-1, pager.canScrollBackward) }
    pageRight { turn(1, pager.canScrollForward) }
    scrollToIndex { page ->
        scope.launch { pager.scrollToPage(page) }
        true
    }
}

/**
 * The pages for [scrollableArea]. That looks at [isScrollInProgress] when a finger comes down: when it is true, the finger holds the pages at
 * once. Otherwise it has to move a little first, and whatever lies below the finger comes before the pages.
 */
private class TouchedPages(val pager: PagerState) : ScrollableState by pager {
    var isOnChart = false

    /** The speed of the last movement of a finger when all of it was very quick, otherwise 0. In pixels per second, positive towards the next page. */
    var flick = 0f

    /** A fling of the list that has just ended starts one of the pages for a moment, although they do not move. There is nothing to hold then. */
    val areOnTheirWay: Boolean get() = pager.isScrollInProgress && pager.currentPageOffsetFraction != 0f
    override val isScrollInProgress: Boolean get() = areOnTheirWay && !isOnChart
}

private class ExactSnap(private val pages: TouchedPages, private val snap: FlingBehavior) : FlingBehavior {
    private val pager = pages.pager

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        // Compose needs three events for a velocity, and there must be no pause of 40 ms before the last one. Otherwise it is 0, and the page
        // goes back when it is not half way. A quick flick can have fewer events, and then the whole of it says how quick it was.
        val flick = pages.flick
        val velocity = if (initialVelocity * flick >= 0 && abs(flick) > abs(initialVelocity)) flick else initialVelocity
        val left = with(snap) { performFling(velocity) }
        // What HorizontalPager does as well: the last thousandth of a page, which is lost by rounding.
        val missing = pager.currentPageOffsetFraction
        if (missing != 0f && abs(missing) < 1e-3) pager.requestScrollToPage(pager.currentPage)
        return left
    }
}

private data class TouchElement(private val pages: TouchedPages) : ModifierNodeElement<TouchNode>() {
    override fun create() = TouchNode(pages)
    override fun update(node: TouchNode) {
        node.pages = pages
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "findsTheChart"
    }
}

/** Has to be outside of the [scrollableArea]: from there, a finger that comes down is seen first. */
private class TouchNode(var pages: TouchedPages) : Modifier.Node(), PointerInputModifierNode {
    /** Where the finger came down when that was between the charts of two pages on their way. */
    private var between: Offset? = null

    private var start = Offset.Zero
    private var startMillis = 0L

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial) return
        pointerEvent.changes.singleOrNull()?.takeIf { it.changedToUpIgnoreConsumed() }?.let { finger ->
            val millis = finger.uptimeMillis - startMillis
            val way = if (requireLayoutDirection() == LayoutDirection.Ltr) start.x - finger.position.x else finger.position.x - start.x
            pages.flick = if (millis in 1..QUICK_MILLIS) 1000 * way / millis else 0f
        }
        val finger = pointerEvent.changes.singleOrNull { it.pressed } ?: return
        if (finger.changedToDownIgnoreConsumed()) {
            start = finger.position
            startMillis = finger.uptimeMillis
            pages.flick = 0f
            val isOnIt = scrollsAloneAt(finger.position)
            // The gap runs across the screen while the pages change. Nobody can aim at it: whoever swipes there means the chart.
            val isBetween = !isOnIt && pages.areOnTheirWay && scrollsAloneAt(finger.position, reach = bounds.width / 2f)
            between = finger.position.takeIf { isBetween }
            pages.isOnChart = isOnIt || isBetween
        }
        val way = finger.position - (between ?: return)
        // No page turns. But the list goes on listening to a finger that moves up or down.
        if (abs(way.x) > abs(way.y)) finger.consume()
    }

    override fun onCancelPointerInput() = Unit
}

/** A finger that comes and goes in this time does not rest in between, and does not turn round. */
private const val QUICK_MILLIS = 200L
