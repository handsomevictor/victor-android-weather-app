package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.IntSize
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The globe has the whole page, the controls lie on it. At its smallest, all of the globe can be seen between them, also on a small
 * phone with a large font: then the card scrolls. In landscape the controls are on the right.
 *
 * @param onWindow gets the free part of the page, before the globe is drawn. While the globe glides to another place, in every frame.
 * @param onLabelRoom gets what the controls cover, at the same time.
 * @param card what the page says below the globe, or beside it. In landscape also about the place that the user has chosen.
 * @param isCardShort when it only says that there is no weather. It has a room of its own: the globe is lower and may be larger. As long
 * as this stays the same, the globe stays where it is when the card becomes smaller, for example because a sentence is not needed any more.
 * @param isCornerFree when nothing can be seen in the room of the [corner].
 * @param isPointInCard when the card is about the chosen place. If it needs their room, the [layers] go as long as it is there.
 * @param room what the globe leaves free above and below it.
 */
@Composable
internal fun GlobeLayout(
    onWindow: (GlobeWindow) -> Unit,
    globe: @Composable () -> Unit,
    layers: @Composable () -> Unit,
    card: @Composable () -> Unit,
    corner: @Composable () -> Unit,
    isCardShort: Boolean,
    modifier: Modifier = Modifier,
    room: GlobeRoom = rememberGlobeRoom(),
    onLabelRoom: (LabelRoom) -> Unit = {},
    isCornerFree: Boolean = false,
    isPointInCard: Boolean = false,
) {
    val statusBar = WindowInsets.statusBars
    val layersAlpha = animateFloatAsState(if (room.needsLayersRoom) 0f else 1f, MaterialTheme.motionScheme.fastEffectsSpec())
    Layout(listOf(globe, layers, card, corner), modifier.fillMaxSize()) { (globe, layers, card, corner), constraints ->
        val page = IntSize(constraints.maxWidth, constraints.maxHeight)
        val isWide = isBesideControls(page)
        val width = if (isWide) minOf(COLUMN.roundToPx(), page.width * 45 / 100) else minOf(page.width - 2 * side, WIDEST_CARD.roundToPx())

        val top = statusBar.getTop(this) + aboveControls
        val placedLayers = layers.first().measure(Constraints(maxWidth = width))
        val underLayers = top + placedLayers.height + gap
        val bottom = page.height - gap
        val cardHeight = when {
            isWide -> bottom - if (isPointInCard) top else underLayers
            else -> minOf(page.height * 55 / 100, bottom - gap - smallestGlobe(page.height) - underLayers)
        }.coerceAtLeast(0)
        val placedCard = card.firstOrNull()?.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = cardHeight))
        val placedCorner = corner.firstOrNull()?.measure(Constraints())
        val placedGlobe = globe.first().measure(Constraints.fixed(page.width, page.height))

        val edges = Edges(page, density, fontScale, top, underLayers, bottom, gap, smallestGlobe(page.height))
        if (isWide) {
            room.stay(edges, needsLayersRoom = isPointInCard && placedCard != null && underLayers + placedCard.height > bottom) {
                besides(edges, width)
            }
        } else {
            room.make(placedCard?.height, isCardShort, edges) { below(edges, it) }
        }
        layout(page.width, page.height) {
            val window = room.window
            val left = if (isWide) page.width - side - width else side
            val cardAt = when {
                isWide -> IntOffset(left, bottom - (placedCard?.height ?: 0))
                else -> IntOffset((page.width - (placedCard?.width ?: 0)) / 2, bottom - (placedCard?.height ?: 0))
            }
            // It moves with the globe, not with the card.
            val cornerAt = when {
                isWide -> IntOffset(left - gap - (placedCorner?.width ?: 0), bottom - (placedCorner?.height ?: 0))
                else -> IntOffset(
                    page.width - side - (placedCorner?.width ?: 0),
                    bottom - gap - room.reserved.below.roundToInt() - (placedCorner?.height ?: 0),
                )
            }
            val areLayersThere = layersAlpha.value > 0
            onWindow(window)
            onLabelRoom(
                LabelRoom(
                    Rect(Offset.Zero, page.toSize()),
                    listOfNotNull(
                        Rect(0f, 0f, page.width.toFloat(), statusBar.getTop(this@Layout).toFloat()),
                        placedLayers.takeIf { areLayersThere }?.areaAt(IntOffset(left, top)),
                        placedCard?.areaAt(cardAt), placedCorner.takeIf { !isCornerFree }?.areaAt(cornerAt),
                    ),
                ),
            )
            placedGlobe.place(0, 0)
            // What has no place cannot be tapped or heard.
            if (areLayersThere) placedLayers.placeWithLayer(left, top) { alpha = layersAlpha.value }
            placedCard?.place(cardAt)
            placedCorner?.place(cornerAt)
        }
    }
}

private fun Placeable.areaAt(place: IntOffset) = Rect(place.toOffset(), Size(width.toFloat(), height.toFloat()))

/** A low page has no room for a card below the globe. There the controls are beside it. */
internal fun Density.isBesideControls(page: IntSize): Boolean = page.width > page.height && page.height < LOW.roundToPx()

/** The sheet is at most so high that the globe has its smallest size above it. Then it scrolls. */
internal fun Density.highestSheet(pageHeight: Int, statusBar: Int): Int =
    pageHeight - statusBar - aboveControls - smallestGlobe(pageHeight) - gap

/**
 * The lines on the page that the globe keeps to, from top to bottom in pixels.
 *
 * @param top of the controls, or of the globe when they are not there.
 * @param underLayers where the globe can begin below the buttons.
 * @param bottom the lowest place for the lower edge of the card.
 */
internal data class Edges(
    val page: IntSize, val density: Float, val fontScale: Float, val top: Int, val underLayers: Int, val bottom: Int, val gap: Int,
    val smallestGlobe: Int,
)

/** What the globe leaves free, in pixels from the upper edge of the page, and from [Edges.bottom]. */
internal data class Reserved(val above: Float, val below: Float) {
    companion object {
        val Converter = TwoWayConverter<Reserved, AnimationVector2D>({ AnimationVector2D(it.above, it.below) }, { Reserved(it.v1, it.v2) })
    }
}

private fun Density.below(edges: Edges, reserved: Reserved): GlobeWindow {
    val free = edges.bottom - edges.gap - reserved.below - reserved.above.toDouble()
    val radius = minOf(edges.page.width / 2.0 - side, free / 2)
    return GlobeWindow(edges.page.width / 2.0, reserved.above + free / 2, radius.coerceAtLeast(1.0))
}

private fun Density.besides(edges: Edges, width: Int): GlobeWindow {
    val left = edges.page.width - side - width
    val radius = minOf(left / 2.0 - side, (edges.bottom - edges.top) / 2.0)
    return GlobeWindow(left / 2.0, (edges.top + edges.bottom) / 2.0, radius.coerceAtLeast(1.0))
}

/**
 * How much of the page the globe leaves to what is above and below it.
 *
 * Below, this is the largest height that the same kind of card has had. The sheet stands in the place of the card. When it would cover a
 * part of the globe, the globe makes room as long as the sheet is open. On a small page that is not enough. Then the buttons for the
 * layers go, too, and come back when the sheet closes.
 */
@Stable
internal class GlobeRoom(private val scope: CoroutineScope) {
    /** The same as for every other movement of the globe that no finger makes. Null for a new place in the same frame. */
    var spring: AnimationSpec<Reserved>? = null

    private var edges: Edges? = null
    private var isCardShort = false
    private var card = 0
    private var sheet = 0
    private var isSheetOfOldPage = false
    private var windowFor: ((Reserved) -> GlobeWindow)? = null
    private var glide: Job? = null
    private var velocity = AnimationVector2D(0f, 0f)
    private var wanted = Reserved(0f, 0f)

    /** Whether what is said about a chosen place needs the room of the buttons for the layers. */
    var needsLayersRoom by mutableStateOf(false)
        private set

    /** Changes in every frame while the globe glides. Only placing may read it: then nothing is composed or measured again. */
    var reserved by mutableStateOf(wanted)
        private set

    /** Where the globe is now. Only for the layout. */
    val window: GlobeWindow get() = windowFor!!(reserved)

    /** Where the globe is when it does not glide any more. */
    val windowAtRest: GlobeWindow? get() = windowFor?.invoke(wanted)

    /**
     * Only for the layout, with everything below the globe.
     *
     * @param card its height. Null while the sheet stands in its place.
     * @param edges in another page nothing has a place yet, so nothing glides.
     */
    fun make(card: Int?, isCardShort: Boolean, edges: Edges, windowFor: (Reserved) -> GlobeWindow) {
        val isNewPage = edges != this.edges
        this.card = when {
            isNewPage -> card ?: 0
            card == null -> this.card
            isCardShort != this.isCardShort -> card
            else -> maxOf(this.card, card)
        }
        // As long as no card has been there, the sheet needs its own room.
        if (card != null) this.isCardShort = isCardShort else if (isNewPage) this.isCardShort = true
        // The sheet is measured again as well.
        if (isNewPage) isSheetOfOldPage = true
        this.edges = edges
        this.windowFor = windowFor
        update(spring.takeIf { !isNewPage })
    }

    /** Only for the layout, with everything beside the globe: no height changes its place. */
    fun stay(edges: Edges, needsLayersRoom: Boolean, windowFor: (Reserved) -> GlobeWindow) {
        this.edges = edges
        this.windowFor = windowFor
        this.needsLayersRoom = needsLayersRoom
    }

    /** @param top the upper edge of the open sheet. Null when it is closed. */
    fun leaveToSheet(top: Float?) {
        val edges = edges ?: return
        // A sheet that becomes smaller moves nothing.
        if (top == null || isSheetOfOldPage) sheet = 0
        isSheetOfOldPage = false
        if (top != null) sheet = maxOf(sheet, (edges.bottom - top).roundToInt())
        update(spring)
    }

    private fun update(spring: AnimationSpec<Reserved>?) {
        val before = wanted
        wanted = reserved(edges!!)
        needsLayersRoom = wanted.above < edges!!.underLayers
        if (wanted != before || spring == null) moveTo(wanted, spring)
    }

    private fun reserved(edges: Edges): Reserved {
        val withCard = Reserved(edges.underLayers.toFloat(), card.toFloat())
        val globe = windowFor!!(withCard)
        if (sheet == 0 || globe.centerY + globe.radius + edges.gap <= edges.bottom - sheet) return withCard
        val below = maxOf(card, sheet).toFloat()
        val hasRoom = edges.bottom - below - edges.gap - edges.underLayers >= edges.smallestGlobe
        return Reserved((if (hasRoom) edges.underLayers else edges.top).toFloat(), below)
    }

    /** A glide that is on its way turns to the new place without a stop. */
    private fun moveTo(target: Reserved, spring: AnimationSpec<Reserved>?) {
        glide?.cancel()
        if (spring == null) {
            reserved = target
            velocity = AnimationVector2D(0f, 0f)
        } else {
            glide = scope.launch {
                val start = Reserved.Converter.convertFromVector(velocity)
                animate(Reserved.Converter, reserved, target, start, spring) { value, speed ->
                    reserved = value
                    velocity = Reserved.Converter.convertToVector(speed)
                }
            }
        }
    }
}

@Composable
internal fun rememberGlobeRoom(): GlobeRoom {
    val scope = rememberCoroutineScope()
    val spring = if (LocalReduceMotion.current) null else MaterialTheme.motionScheme.slowSpatialSpec<Reserved>()
    return remember(scope) { GlobeRoom(scope) }.also { it.spring = spring }
}

private val Density.side get() = Dimens.pagePadding.roundToPx()
private val Density.gap get() = Dimens.cardGap.roundToPx()
private val Density.aboveControls get() = 8.dp.roundToPx()

/** The free height that the globe always has. A finger can still turn it, and the labels of some places have room. */
private fun Density.smallestGlobe(pageHeight: Int) = minOf(SMALLEST_GLOBE.roundToPx(), pageHeight * 3 / 10)
private val SMALLEST_GLOBE = 136.dp

/** A page that is lower than this has no room for a card below the globe. */
private val LOW = 480.dp
private val COLUMN = 360.dp
private val WIDEST_CARD = 480.dp
