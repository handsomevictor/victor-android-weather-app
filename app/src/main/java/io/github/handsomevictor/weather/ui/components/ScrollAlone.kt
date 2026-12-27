package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

/**
 * Scrolls to the side, for a chart on a page that can itself be swiped to the side. A finger that starts on the
 * chart never moves the page, also not at the end of the chart. There the chart stretches, as everywhere on Android.
 */
@Composable
fun Modifier.horizontalScrollAlone(state: ScrollState): Modifier {
    val edge = rememberOverscrollEffect()
    val alone = remember(edge) { ScrollAlone(edge) }
    return then(AloneElement).nestedScroll(alone).horizontalScroll(state, overscrollEffect = alone.effect, flingBehavior = rememberSmoothFling())
}

/**
 * Keeps what the chart does not use of a movement, so that nothing is left for the page. The chart itself would then
 * believe that it had used everything and stand still at its end, so its [effect] is told how much was really left.
 */
internal class ScrollAlone(edge: OverscrollEffect?) : NestedScrollConnection {
    private var kept = Offset.Zero
    private var keptVelocity = Velocity.Zero

    val effect: OverscrollEffect? = edge?.let { platform ->
        object : OverscrollEffect by platform {
            override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset =
                platform.applyToScroll(delta, source) { available ->
                    kept = Offset.Zero
                    performScroll(available) - kept
                }

            override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) =
                platform.applyToFling(velocity) { available ->
                    keptVelocity = Velocity.Zero
                    performFling(available) - keptVelocity
                }
        }
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(available.x, 0f).also { kept = it }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(available.x, 0f).also { keptVelocity = it }
}

/**
 * Whether something below this node that scrolls alone is at this [position] of the node.
 *
 * @param reach so far to both sides of its middle it counts as well.
 */
internal fun DelegatableNode.scrollsAloneAt(position: Offset, reach: Float = 0f): Boolean {
    val here = requireLayoutCoordinates()
    var isThere = false
    traverseDescendants(AloneElement) { node ->
        val other = node.requireLayoutCoordinates()
        val seen = here.localBoundingBoxOf(other)
        val isBeside = position.y in seen.top..<seen.bottom &&
            abs(position.x - here.localBoundingBoxOf(other, clipBounds = false).center.x) <= reach
        isThere = isBeside || seen.contains(position)
        if (isThere) TraverseDescendantsAction.CancelTraversal else TraverseDescendantsAction.ContinueTraversal
    }
    return isThere
}

/** Marks what scrolls alone, for [scrollsAloneAt]. */
private data object AloneElement : ModifierNodeElement<AloneNode>() {
    override fun create() = AloneNode()
    override fun update(node: AloneNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "scrollsAlone"
    }
}

private class AloneNode : Modifier.Node(), TraversableNode {
    override val traverseKey: Any = AloneElement
}
