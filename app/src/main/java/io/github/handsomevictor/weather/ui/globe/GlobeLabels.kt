package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsPropertyKey
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * The free part of the page, in pixels.
 *
 * @param covers what lies on the globe: the status bar, the buttons, the card and the sheet.
 */
@Immutable
internal data class LabelRoom(val page: Rect, val covers: List<Rect>) {
    /** From something on the globe to the next thing that would cut it. Negative when it is cut already. */
    fun around(area: Rect): Float = minOf(
        minOf(area.left - page.left, page.right - area.right), minOf(area.top - page.top, page.bottom - area.bottom),
        covers.minOfOrNull(area::distanceTo) ?: Float.POSITIVE_INFINITY,
    )

    operator fun plus(cover: Rect?) = if (cover == null) this else copy(covers = covers + cover)

    companion object {
        val Endless = LabelRoom(Rect(-1e9f, -1e9f, 1e9f, 1e9f), emptyList())
    }
}

/** To the side, or up and down, whichever is larger. Negative when the two overlap. */
internal fun Rect.distanceTo(other: Rect): Float =
    maxOf(maxOf(other.left - right, left - other.right), maxOf(other.top - bottom, top - other.bottom))

/** Where a label is, seen from its dot. The first one is the best. */
internal enum class LabelSide {
    Above, Below, Right, Left;

    fun areaAt(dot: Offset, size: Size, distance: Float): Rect = when (this) {
        Above -> Rect(Offset(dot.x - size.width / 2, dot.y - distance - size.height), size)
        Below -> Rect(Offset(dot.x - size.width / 2, dot.y + distance), size)
        Right -> Rect(Offset(dot.x + distance, dot.y - size.height / 2), size)
        Left -> Rect(Offset(dot.x - distance - size.width, dot.y - size.height / 2), size)
    }
}

/**
 * A place that can be seen on the globe.
 *
 * @param mark the dot, with the ring around it.
 * @param size of the label. Null when it has none.
 * @param distance from the middle of the dot to the label.
 * @param avoids what this label never lies on, besides what the [LabelRoom] says.
 */
internal class LabelSpot(
    val key: Any, val dot: Offset, val mark: Rect, val size: Size?, private val distance: Float,
    private val avoids: List<Rect> = emptyList(),
) {
    fun areaAt(side: LabelSide): Rect = side.areaAt(dot, size!!, distance)

    /** From something of this place to the next thing that it must not touch. */
    fun spaceAround(area: Rect, room: LabelRoom): Float = minOf(room.around(area), avoids.minOfOrNull(area::distanceTo) ?: Float.POSITIVE_INFINITY)
}

/**
 * Which side of its dot each label is on. Places without an entry have no label: nothing may cut a label, and labels do not lie on
 * each other. The first place chooses first.
 *
 * The labels stay calm while the globe turns: a label keeps its side as long as there is room for it, and it only comes back to a better
 * one when there is more room than it needs. So a finger that trembles moves nothing.
 *
 * @param before the sides until now, null for a place that had no label. A place that is missing here is new.
 * @param gap the smallest distance from a label to everything else.
 * @param lead the additional room that a label needs to come to another side.
 */
internal fun labelSides(
    spots: List<LabelSpot>, room: LabelRoom, before: Map<Any, LabelSide?>, gap: Float, lead: Float,
): Map<Any, LabelSide> {
    val labels = mutableMapOf<LabelSpot, Rect>()
    val sides = mutableMapOf<Any, LabelSide>()
    for (spot in spots) {
        if (spot.size == null) continue
        val isNew = spot.key !in before
        val last = before[spot.key]
        val forDot = if (isNew || last != null) 0f else gap
        // A label without its dot says nothing. And of two places that look like one, only the first has a number.
        val isDotFree = spot.spaceAround(spot.mark, room) >= forDot && labels.all { (other, label) ->
            other.mark.distanceTo(spot.mark) >= forDot && label.distanceTo(spot.mark) >= forDot
        }
        if (!isDotFree) continue
        fun isFree(side: LabelSide): Boolean {
            val area = spot.areaAt(side)
            val needed = if (isNew || side == last) gap else gap + lead
            return spot.spaceAround(area, room) >= needed && labels.values.all { it.distanceTo(area) >= needed }
        }
        fun hidesNone(side: LabelSide, others: Collection<LabelSpot>): Boolean {
            val needed = if (isNew || side == last) 0f else lead
            return others.all { it === spot || it.mark.distanceTo(spot.areaAt(side)) >= needed }
        }
        fun hidesNoDot(side: LabelSide) = hidesNone(side, spots)
        // It rather hides the dot of another place than not to be there. But not one with a label, which would say nothing without it.
        val free = LabelSide.entries.filter { isFree(it) && hidesNone(it, labels.keys) }
        val side = free.firstOrNull(::hidesNoDot) ?: free.firstOrNull() ?: continue
        labels[spot] = spot.areaAt(side)
        sides[spot.key] = side
    }
    return sides
}

/**
 * Labels come and go in a moment, and the way there always ends: while the globe rests, a label is complete or not there at all. If it
 * were as pale as its distance from the edge asks for, nobody could read it. A label that changes its side goes first, and comes again
 * on the other side.
 */
@Stable
internal class LabelFades(private val scope: CoroutineScope, private val fade: AnimationSpec<Float>) {
    private class Label(var wanted: LabelSide?) {
        var side by mutableStateOf(wanted)
        val alpha = Animatable(if (wanted == null) 0f else 1f)
        var job: Job? = null
    }

    private val labels = mutableStateMapOf<Any, Label>()

    /** Where the labels are going to be. */
    val sides: Map<Any, LabelSide?> get() = labels.mapValues { (_, label) -> label.wanted }

    /** Null for a place that is new. */
    fun alphaOf(key: Any): Float? = labels[key]?.alpha?.value

    /** Where the label is now. Null when it has none, and for a place that is new. */
    fun sideOf(key: Any): LabelSide? = labels[key]?.side

    /** Whether it does not go away from there. */
    fun stays(key: Any): Boolean = labels[key]?.run { side == wanted } != false

    /**
     * @param all every place, also those without a label now. The cities of the world are not among them, because they are too many: they come
     * with their first label, and are forgotten when it is gone.
     */
    fun show(sides: Map<Any, LabelSide>, all: Set<Any>) {
        fun isOver(key: Any) = key !is GlobeCity || key !in sides && labels[key]?.run { wanted == null && alpha.value == 0f } == true
        for (key in labels.keys.toList()) if (key !in all && isOver(key)) labels.remove(key)
        for (key in all + sides.keys + labels.keys) {
            val side = sides[key]
            val label = labels.getOrPut(key) { Label(if (key is GlobeCity) null else side) }
            if (label.wanted == side) continue
            label.wanted = side
            label.job?.cancel()
            label.job = scope.launch {
                if (label.side != side) {
                    if (label.alpha.value > 0) label.alpha.animateTo(0f, fade)
                    label.side = side
                }
                if (side != null) label.alpha.animateTo(1f, fade)
            }
        }
    }
}

/** @param ring the place that the user has tapped. */
@Composable
internal fun rememberLabelFades(
    motion: GlobeMotion, markers: GlobeMarkers, room: () -> LabelRoom = { LabelRoom.Endless }, ring: () -> GeoPoint? = { null },
): LabelFades {
    val scope = rememberCoroutineScope()
    val fade = if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val fades = remember(scope, fade) { LabelFades(scope, fade) }
    LaunchedEffect(motion, markers, fades) {
        snapshotFlow { motion.view?.let { markers.sides(it, fades.sides, room(), ring()) } }.filterNotNull().distinctUntilChanged()
            .collect { fades.show(it, markers.keys) }
    }
    return fades
}

/** A label on the screen. */
@Immutable
internal data class ShownLabel(val key: Any, val text: String, val area: Rect, val alpha: Float, val side: LabelSide)

/** What is drawn on the page. No other node knows it, and tests must be able to measure it. A screen reader ignores it. */
internal data class DrawnGlobe(val window: GlobeWindow, val labels: List<ShownLabel>)

internal val DrawnGlobeKey = SemanticsPropertyKey<() -> DrawnGlobe?>("DrawnGlobe")
