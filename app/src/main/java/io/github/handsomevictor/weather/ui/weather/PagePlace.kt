package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Keeps what the user reads where it is when something else on the page becomes higher or lower: in another language,
 * when a card comes or goes, or when the window changes. The scroll state alone only knows a distance from the top.
 */
@Stable
internal class PagePlace(private val scroll: ScrollState, private val header: HeaderState) {
    private class Card(val id: Any, val top: Int)

    /** From the last layout: the cards, the last position, the height of the window, and how far the header shrinks. */
    private var cards = emptyList<Card>()
    private var end = 0
    private var window = 0
    private var shrinks = 0

    /** Where the page belongs. It stays until the user scrolls, so that there and back ends at the same place. */
    private var target: () -> Int? = { null }
    private var reached = 0

    /** Comes before the modifier that scrolls, so that the page is in its place in the same frame. */
    val keeper = Modifier.layout { measurable, constraints ->
        // Not observed. The page would otherwise be measured again in every frame while it scrolls.
        Snapshot.withoutReadObservation { if (scroll.value != reached) target = whereIs(scroll.value) }
        val page = measurable.measure(constraints)
        Snapshot.withoutReadObservation {
            window = page.height
            end = scroll.maxValue
            shrinks = header.expandedHeight - header.collapsedHeight
            target()?.let { scroll.dispatchRawDelta((it - scroll.value).toFloat()) }
            reached = scroll.value
        }
        layout(page.width, page.height) { page.place(0, 0) }
    }

    fun measured(ids: List<Any>, tops: IntArray) {
        cards = ids.mapIndexed { index, id -> Card(id, tops[index]) }
    }

    /** Null as an answer means that nothing is there any more that could keep its place. */
    private fun whereIs(position: Int): () -> Int? {
        val (before, last) = shrinks to cards.lastOrNull()?.id
        // The header is as small as it was.
        if (position <= before) return { if (position == 0) 0 else (position * shrinks / before.toFloat()).roundToInt() }
        // The end stays the end.
        if (position == end) return { end.takeIf { cards.lastOrNull()?.id == last } }
        // The first card that begins below the header, or the one that fills the window.
        val visible = position + header.collapsedHeight until position + window
        val card = cards.firstOrNull { it.top in visible } ?: cards.lastOrNull { it.top < visible.first } ?: return { null }
        val distance = card.top - position
        return { cards.firstOrNull { it.id == card.id }?.let { it.top - distance } }
    }
}

/** The [layoutId] of cards that have the gap below them themselves, so that it opens and closes together with them. */
internal const val BRINGS_GAP = "with gap"

/**
 * The cards of a page, one below the other. They begin below the [header]. A card keeps its place when it has a [layoutId].
 *
 * @param endsAtHeader the header has no background of its own, so nothing of the cards is drawn behind it.
 */
@Composable
internal fun PageCards(
    place: PagePlace,
    scroll: ScrollState,
    header: HeaderState,
    modifier: Modifier = Modifier,
    endsAtHeader: Boolean = false,
    cards: @Composable () -> Unit,
) {
    val end = if (endsAtHeader) Modifier.drawWithContent { clipRect(top = header.collapsedHeight.toFloat()) { this@drawWithContent.drawContent() } } else Modifier
    val moving = modifier.then(end).then(place.keeper).verticalScroll(scroll, flingBehavior = rememberSmoothFling()).roomFor(header)
    Layout(cards, moving) { measurables, constraints ->
        val edge = Dimens.pagePadding.roundToPx()
        val gap = Dimens.cardGap.roundToPx()
        val shown = measurables.map { it.measure(Constraints(maxWidth = (constraints.maxWidth - 2 * edge).coerceAtLeast(0))) }
        val tops = IntArray(shown.size)
        var bottom = 0
        for ((index, card) in shown.withIndex()) {
            tops[index] = bottom
            if (card.height > 0) bottom += card.height + if (measurables[index].layoutId == BRINGS_GAP) 0 else gap
        }
        val above = Snapshot.withoutReadObservation { header.expandedHeight }
        place.measured(measurables.mapIndexed { index, card -> card.layoutId ?: index }, IntArray(tops.size) { tops[it] + above })
        layout(constraints.maxWidth, max(bottom, constraints.minHeight)) { shown.forEachIndexed { index, card -> card.placeRelative(edge, tops[index]) } }
    }
}
