package io.github.handsomevictor.weather.ui.weather

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.FittingTitle
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.weather.sky.LocalOnSky
import io.github.handsomevictor.weather.ui.weather.sky.OnSky
import io.github.handsomevictor.weather.ui.weather.sky.TextPlaces
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How far the header is collapsed. It is measured before the page below it, which starts where it ends. */
@Stable
class HeaderState(val scroll: ScrollState) {
    var expandedHeight by mutableIntStateOf(0)
        private set
    var collapsedHeight by mutableIntStateOf(0)
        private set
    internal var room: RoomNode? = null

    /** The texts at a [progress], see [addTexts]. */
    private var texts by mutableStateOf<TextPlaces.(progress: Float) -> Unit>({})

    /** How far the texts at the left reach to the right. */
    internal var textRight by mutableIntStateOf(0)
        private set

    /** The upper right corner of those beside the buttons. */
    internal var textCorner by mutableStateOf(Offset.Zero)
        private set

    internal fun measured(expanded: Int, collapsed: Int, textRight: Int, textCorner: Offset, texts: TextPlaces.(progress: Float) -> Unit) {
        val isNew = expanded != expandedHeight
        expandedHeight = expanded
        collapsedHeight = collapsed
        this.textRight = textRight
        this.textCorner = textCorner
        this.texts = texts
        // Otherwise the page would follow one frame later, which looks like a jump.
        if (isNew) room?.invalidateMeasurement()
    }

    /** 0 at the top of the page, 1 when the header is as small as it gets. Only for drawing: it changes in every frame. */
    val progress: Float
        get() {
            val range = expandedHeight - collapsedHeight
            return if (range <= 0) 1f else (scroll.value / range.toFloat()).coerceIn(0f, 1f)
        }

    /** Tells the sky where the texts are. Only for drawing. */
    internal fun addTexts(places: TextPlaces, everywhere: Boolean) {
        if (everywhere) {
            places.texts(0f)
            places.texts(1f)
        } else {
            places.texts(progress)
        }
    }

    /** How far the page has moved below the collapsed header, in pixels. */
    val covered: Int get() = (scroll.value - (expandedHeight - collapsedHeight)).coerceAtLeast(0)
}

/** Leaves as much room above the page as the header needs. */
internal fun Modifier.roomFor(header: HeaderState): Modifier = this then RoomElement(header)

private data class RoomElement(val header: HeaderState) : ModifierNodeElement<RoomNode>() {
    override fun create() = RoomNode(header)
    override fun update(node: RoomNode) {
        node.leave()
        node.header = header
        node.enter()
        node.invalidateMeasurement()
    }
}

internal class RoomNode(var header: HeaderState) : Modifier.Node(), LayoutModifierNode {
    override val shouldAutoInvalidate get() = false
    override fun onAttach() = enter()
    override fun onDetach() = leave()

    fun enter() {
        header.room = this
    }

    fun leave() {
        if (header.room === this) header.room = null
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val room = Snapshot.withoutReadObservation { header.expandedHeight }
        val page = measurable.measure(constraints.offset(vertical = -room))
        return layout(page.width, room + page.height) { page.place(0, room) }
    }
}

/**
 * The name of the place and the line below it, into which the large temperature shrinks. They have the same sizes on
 * every page, so that the buttons beside them can stand still while the pages move.
 */
internal class FirstLines(
    /** Not asked from the number itself: while its digits roll, it reports the line of an old digit, and keeps it. */
    val digit: TextLayoutResult,
    /** "当前位置" becomes "Paris" when the name is found. Chinese letters are higher, so both get their room. */
    val highestName: TextLayoutResult,
)

/** How much the large number shrinks. */
private val Density.pinnedScale get() = PINNED_SIZE.toPx() / LARGE_SIZE.toPx()

private fun Density.pinnedHeight(lines: FirstLines): Int = (lines.digit.size.height * pinnedScale).roundToInt()

private enum class NumberAs { Text, LargePicture, SmallPicture }

/**
 * The large number as a picture while it shrinks. As a text, Android would draw every digit anew in each of its many sizes and send them to
 * the graphics chip: that took longer than everything else on the page together. At both ends of the way it is a text again.
 *
 * A picture that shrinks to less than a half gets rough edges, so a second one with half the size takes over there.
 */
@Composable
private fun Modifier.shrinksWith(header: HeaderState): Modifier {
    val density = LocalDensity.current
    val kind by remember(header, density) {
        val smallest = density.pinnedScale
        derivedStateOf {
            val progress = header.progress
            if (progress == 0f || progress == 1f) NumberAs.Text else if (lerp(1f, smallest, progress) >= 0.5f) NumberAs.LargePicture else NumberAs.SmallPicture
        }
    }
    val large = rememberGraphicsLayer().apply { compositingStrategy = LayerStrategy.Offscreen }
    val small = rememberGraphicsLayer().apply { compositingStrategy = LayerStrategy.Offscreen }
    return drawWithContent {
        if (kind == NumberAs.Text) return@drawWithContent drawContent()
        val (picture, scale) = if (kind == NumberAs.LargePicture) large to 1f else small to 0.5f
        picture.record(size = IntSize(ceil(size.width * scale).toInt(), ceil(size.height * scale).toInt())) {
            scale(scale, pivot = Offset.Zero) { this@drawWithContent.drawContent() }
        }
        scale(1 / scale, pivot = Offset.Zero) { drawLayer(picture) }
    }
}

/** The height of the first lines when no text in them is wrapped. The buttons are in the middle of it. */
internal fun Density.usualHeight(lines: FirstLines): Int =
    max(Dimens.touchTarget.roundToPx(), lines.highestName.size.height + NAME_TO_LINE.roundToPx() + pinnedHeight(lines))

@Composable
internal fun rememberFirstLines(): FirstLines {
    val measurer = rememberTextMeasurer()
    val number = MaterialTheme.typography.displayLarge
    val name = MaterialTheme.typography.headlineSmall
    return remember(measurer, number, name) { FirstLines(measurer.measure("0", number), measurer.measure("国", name)) }
}

/**
 * The name of the place and the large temperature. While the page scrolls, the temperature shrinks into the
 * line below the name. Only the drawing changes then: nothing is measured or composed.
 *
 * @param away how far the page is swiped to the side, see [PlacePage].
 */
@Composable
fun WeatherHeader(state: WeatherState, header: HeaderState, away: () -> Float, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val sky = LocalOnSky.current
    CompositionLocalProvider(LocalContentColor provides (sky?.text ?: AppTheme.colors.textPrimary)) {
        HeaderTexts(state, header, away, onRefresh, sky, modifier)
    }
}

/** The colour of the smaller texts: on the sky all of them have the same one. */
@Composable
private fun soft(onPlainBackground: Color): Color = LocalOnSky.current?.soft ?: onPlainBackground

@Composable
private fun HeaderTexts(state: WeatherState, header: HeaderState, away: () -> Float, onRefresh: () -> Unit, sky: OnSky?, modifier: Modifier) {
    val colors = AppTheme.colors
    val soft = soft(colors.textSecondary)
    val page = (state.content as? WeatherContent.Loaded)?.page
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    val lines = rememberFirstLines()
    val numberStyle = MaterialTheme.typography.displayLarge
    val nameStyle = MaterialTheme.typography.headlineSmall
    Layout(
        contents = listOf(
            {
                FittingTitle(
                    state.title, nameStyle.copy(color = LocalContentColor.current), smallest = 14.sp,
                    modifier = Modifier.semantics { heading(); traversalIndex = READ_NAME },
                )
            },
            { state.subtitle?.let { Subtitle(it, state.isUpdating, state.isPulled, onRefresh) } },
            {
                when {
                    page != null -> RollingNumber(
                        page.temperature, page.degrees, numberStyle, Modifier.semantics { traversalIndex = READ_WEATHER }.shrinksWith(header),
                    )
                    state.content == WeatherContent.Loading -> NumberSkeleton()
                }
            },
            {
                when {
                    page != null -> Details(page)
                    state.content == WeatherContent.Loading -> DetailsSkeleton()
                }
            },
            {
                page?.summary?.let {
                    val style = MaterialTheme.typography.bodySmall
                    WholeWords(it, Modifier.semantics { traversalIndex = READ_WEATHER }, color = soft, style = style)
                }
            },
        ),
        modifier = modifier
            .fillMaxWidth()
            // With large letters it can be higher than a small phone. Compose would put its middle in the middle of the screen, and the name of
            // the place would stand behind the clock.
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .drawBehind {
                // On the sky the cards end below the header instead, see [PageCards].
                if (sky == null) drawRect(colors.background, size = Size(size.width, header.collapsedHeight.toFloat()))
                val line = 1.dp.toPx()
                val alpha = (header.covered / 8.dp.toPx()).coerceIn(0f, 1f)
                if (alpha > 0) drawRect(sky?.line ?: colors.divider, Offset(0f, header.collapsedHeight - line), Size(size.width, line), alpha)
            },
    ) { parts, constraints ->
        val (names, subtitles, numbers, detailBlocks, summaries) = parts
        val width = constraints.maxWidth
        val edge = Dimens.pagePadding.roundToPx()
        val gap = 8.dp.roundToPx()
        // The large texts stand a little further in than the cards, as in the design.
        val inset = edge + 4.dp.roundToPx()

        fun List<Measurable>.measureIn(maxWidth: Int) = firstOrNull()?.measure(Constraints(maxWidth = maxWidth.coerceAtLeast(0)))

        // The buttons are not on the page, but they need their room.
        val buttons = BUTTONS_WIDTH.roundToPx()
        val name = names.first().measure(Constraints(maxWidth = width - 2 * edge - buttons - gap))
        val nameDown = (lines.highestName.firstBaseline - name[FirstBaseline]).roundToInt().coerceAtLeast(0)
        val nameHeight = max(nameDown + name.height, lines.highestName.size.height)
        val subtitle = subtitles.measureIn(width - 2 * edge - buttons - gap)
        val number = numbers.firstOrNull()?.measure(Constraints())
        val details = detailBlocks.measureIn(width - 2 * inset)

        // A long number in a very large font is smaller from the beginning.
        val large = if (number == null) 1f else min(1f, (width - 2 * inset).toFloat() / number.width)
        val small = pinnedScale
        val summaryStart = edge + ((number?.width ?: 0) * small).roundToInt() + gap
        val summary = summaries.measureIn(width - edge - buttons - gap - summaryStart)

        val top = statusBar + ABOVE_NAME.roundToPx()
        val nameToLine = NAME_TO_LINE.roundToPx()
        val numberBaseline = if (number == null) 0f else lines.digit.firstBaseline
        val summaryDown = if (summary == null) 0 else (numberBaseline * small).roundToInt() - summary[FirstBaseline]
        // Also without a number, so that the name and the buttons stay where they are when the weather comes.
        val pinnedLine = max(pinnedHeight(lines), summaryDown + (summary?.height ?: 0))
        val texts = nameHeight + nameToLine + max(subtitle?.height ?: 0, pinnedLine)
        val row = max(Dimens.touchTarget.roundToPx(), texts)
        val textTop = top + (row - texts) / 2
        val lineTop = textTop + nameHeight + nameToLine
        // Without a place, nothing comes below the title, and it stands in the middle beside the buttons.
        val nameTop = nameDown + if (state.content == WeatherContent.NeedsLocation) top + (row - nameHeight) / 2 else textTop

        // The font leaves room above and below the digits that the design does not have.
        val air = if (number == null) 0 else (max(0f, number.height - LARGE_SIZE.toPx()) / 2 * large).roundToInt()
        val numberTop = top + row + 16.dp.roundToPx() - air
        val detailsTop = numberTop + ((number?.height ?: 0) * large).roundToInt() - air + 6.dp.roundToPx()
        val collapsed = top + row + gap
        val expanded = if (number == null && details == null) collapsed + 4.dp.roundToPx() else detailsTop + (details?.height ?: 0) + Dimens.cardGap.roundToPx()
        // Texts beside the buttons would pass below them when the page is swiped, so they fade in and out on the way.
        fun besideButtons() = (1 - 2 * abs(away())).coerceIn(0f, 1f)
        fun numberTop(progress: Float) = lerp(numberTop.toFloat(), lineTop.toFloat(), progress)
        fun scale(progress: Float) = lerp(large, small, progress)

        // The cards come closer to the number than they are at first: the lines between them lose their space.
        // They are gone when the cards would touch them, and stay in the middle until then.
        val above = 6.dp.toPx()
        val below = Dimens.cardGap.toPx()
        val numberMoves = numberTop - lineTop + (number?.height ?: 0) * (large - small)
        val cardsComeCloser = (expanded - collapsed) - numberMoves
        val detailsGoneAt = if (cardsComeCloser <= 0) GONE_AT else min(GONE_AT, (above + below) / cardsComeCloser)
        fun detailsMove(progress: Float) = -progress * (numberMoves + cardsComeCloser * above / (above + below))
        fun numberLeft(progress: Float) = lerp(inset.toFloat(), edge.toFloat(), progress)
        fun summaryLeft(progress: Float) = numberLeft(progress) + (number?.width ?: 0) * scale(progress) + gap
        fun summaryTop(progress: Float) = numberTop(progress) + numberBaseline * scale(progress) - (summary?.get(FirstBaseline) ?: 0)

        fun TextPlaces.add(text: Placeable?, left: Float, top: Float, scale: Float = 1f) {
            if (text != null) add(left, top, left + text.width * scale, top + text.height * scale)
        }
        val textRight = listOfNotNull(name to edge, subtitle?.let { it to edge }, number?.let { it to inset }, details?.let { it to inset }, summary?.let { it to summaryStart })
            .maxOf { (text, left) -> left + text.width }
        val besideButtonsRight = maxOf(edge + max(name.width, subtitle?.width ?: 0), if (summary == null) 0 else summaryStart + summary.width)
        header.measured(expanded, collapsed, textRight, Offset(besideButtonsRight.toFloat(), nameTop.toFloat())) { progress ->
            // The clock and the signs of the phone.
            add(0f, 0f, width * PHONE_SIGNS, statusBar.toFloat())
            add(width * (1 - PHONE_SIGNS), 0f, width.toFloat(), statusBar.toFloat())
            // From the dots above it.
            add(edge.toFloat(), statusBar.toFloat(), edge.toFloat() + name.width, (nameTop + name.height).toFloat())
            if (progress < GONE_AT) add(subtitle, edge.toFloat(), lineTop.toFloat())
            if (progress < detailsGoneAt) add(details, inset.toFloat(), detailsTop + detailsMove(progress))
            // Not the room that the font leaves above and below the digits.
            val scale = scale(progress)
            number?.let { add(numberLeft(progress), numberTop(progress) + air * scale / large, numberLeft(progress) + it.width * scale, numberTop(progress) + it.height * scale - air * scale / large) }
            if (progress > APPEARS_AT) add(summary, summaryLeft(progress), summaryTop(progress))
            // The two round buttons, which stand above the pages.
            val buttonsTop = statusBar + ABOVE_NAME.toPx() + (usualHeight(lines) - Dimens.touchTarget.toPx()) / 2
            add(width - edge - buttons.toFloat(), buttonsTop, (width - edge).toFloat(), buttonsTop + Dimens.touchTarget.toPx())
        }

        layout(width, expanded) {
            name.placeWithLayer(edge, nameTop) { alpha = besideButtons() }
            subtitle?.placeWithLayer(edge, lineTop) { alpha = (1 - header.progress / GONE_AT) * besideButtons() }
            details?.placeWithLayer(inset, detailsTop) {
                val progress = header.progress
                alpha = 1 - progress / detailsGoneAt
                translationY = detailsMove(progress)
            }
            number?.placeWithLayer(0, 0) {
                val progress = header.progress
                alpha = lerp(1f, besideButtons(), progress)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale(progress)
                scaleY = scaleX
                translationX = numberLeft(progress)
                translationY = numberTop(progress)
            }
            summary?.placeWithLayer(0, 0) {
                val progress = header.progress
                alpha = (progress - APPEARS_AT) / (1 - APPEARS_AT) * besideButtons()
                translationX = summaryLeft(progress)
                translationY = summaryTop(progress)
            }
        }
    }
}

/** Pulling the page down is a gesture that a screen reader does not have. There, the line with the time of the update has an action for it. */
@Composable
private fun Subtitle(text: String, isUpdating: Boolean, isPulled: Boolean, onRefresh: () -> Unit) {
    val updating = stringResource(R.string.weather_updating)
    val refresh = stringResource(R.string.weather_refresh)
    // Then it reads what has come of it. Not after every refresh: nobody has asked for the others.
    var saysResult by remember { mutableStateOf(false) }
    LaunchedEffect(isPulled) {
        if (!isPulled) delay(RESULT_MILLIS)
        saysResult = isPulled
    }
    Row(
        Modifier.semantics(mergeDescendants = true) {
            traversalIndex = READ_NAME
            customActions = listOf(CustomAccessibilityAction(refresh) { onRefresh().let { true } })
            if (saysResult) liveRegion = LiveRegionMode.Polite
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = soft(AppTheme.colors.textSecondary)
        WholeWords(text, Modifier.weight(1f, fill = false), color = color, style = MaterialTheme.typography.labelMedium)
        AnimatedVisibility(isUpdating, enter = fadeIn(), exit = fadeOut()) {
            CircularProgressIndicator(
                Modifier.padding(start = 6.dp).size(10.dp).semantics { contentDescription = updating },
                color = color, strokeWidth = 1.5.dp,
            )
        }
    }
}

@Composable
private fun Details(page: WeatherPage) {
    val early = Modifier.semantics { traversalIndex = READ_WEATHER }
    val sky = LocalOnSky.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        page.summary?.let { WholeWords(it, early, style = MaterialTheme.typography.titleSmall) }
        page.comparison?.let { WholeWords(it, early, color = soft(AppTheme.colors.textSecondary), style = MaterialTheme.typography.bodySmall) }
        page.station?.let { Text(it, early, color = soft(AppTheme.colors.textTertiary), style = MaterialTheme.typography.labelMedium) }
    }
}

/**
 * The order for a screen reader: the name of the place, the buttons beside it, the weather of now, and then the cards. Every text has its
 * own number, because TalkBack stops at everything that lies directly in a pager, also at a group around them that has nothing to say.
 */
private const val READ_NAME = -3f
internal const val READ_BUTTONS = -2f
private const val READ_WEATHER = -1f

/** From the status bar to the first line. */
internal val ABOVE_NAME = 12.dp
private val NAME_TO_LINE = 2.dp

/** So wide a part of the status bar has texts, at each side. The camera is often in the middle. */
private const val PHONE_SIGNS = 0.3f

private val LARGE_SIZE = 88.sp
private val PINNED_SIZE = 22.sp

/** The small texts are gone after this part of the way, before the number gets there. */
private const val GONE_AT = 0.4f
private const val APPEARS_AT = 0.6f

/** So long after a refresh, a screen reader has seen the new text. */
private const val RESULT_MILLIS = 1_000L
