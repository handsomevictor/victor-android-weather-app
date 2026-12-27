package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion

/**
 * One bar for the days and one for the nights, for each place. They go from P10 to P90, with a cut at the
 * median. When the month changes they glide to their new places, because the axis is the same for all months.
 */
@Composable
internal fun TemperatureStrips(card: TemperatureCard, places: List<PlaceKey>, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val small = MaterialTheme.typography.labelSmall
    val label = MaterialTheme.typography.labelMedium
    val colors = AppTheme.colors
    val climate = climateColors()
    // Each strip stays the one of its place, also when another place goes away.
    val positions = card.groups.flatMapIndexed { group, its ->
        its.strips.mapIndexed { place, strip -> key(group, places[place].slot) { glidingStrip(strip) } }
    }
    BoxWithConstraints(modifier) {
        val picture = remember(card, places, maxWidth, density, measurer, small, label) {
            StripPicture(card, isAlone = !places.isComparison, maxWidth.value, density, measurer, small, label)
        }
        Canvas(
            Modifier.size(maxWidth, picture.height.dp).semantics {
                contentDescription = card.groups.flatMap { it.strips }.mapNotNull { it?.description }.joinToString("\n")
            },
        ) { drawStrips(picture, places, positions, colors, climate) }
    }
}

/** The positions of a strip while it moves, from 0 to 1. Read them only while drawing. */
private class GlidingStrip(val low: () -> Float, val median: () -> Float, val high: () -> Float)

@Composable
private fun glidingStrip(strip: Strip?): GlidingStrip {
    // A strip that was not there grows out of the middle.
    val low = gliding(strip?.low ?: 0.5f)
    val median = gliding(strip?.median ?: 0.5f)
    val high = gliding(strip?.high ?: 0.5f)
    return remember(low, median, high) { GlidingStrip(low, median, high) }
}

/** Follows [target] with a spring. Without animations it is there in the same frame. */
@Composable
internal fun gliding(target: Float): () -> Float {
    if (LocalReduceMotion.current) return { target }
    val moving = animateFloatAsState(target, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "gliding")
    return remember(moving) { { moving.value } }
}

/** The texts and the places of the lines, in dp from the top left. */
private class StripPicture(
    val card: TemperatureCard,
    /** The only place needs no mark beside its bars. */
    val isAlone: Boolean,
    val width: Float,
    density: Density,
    measurer: TextMeasurer,
    small: TextStyle,
    label: TextStyle,
) {
    /** One for each strip. */
    class Row(val middle: Float, val low: TextLayoutResult, val median: TextLayoutResult, val high: TextLayoutResult)

    val labels: List<TextLayoutResult>
    val labelTops: List<Float>
    val rows: List<Row?>
    /** Every second one is null when there is no room for all of them. */
    val ticks: List<TextLayoutResult?>
    val left: Float
    val right: Float

    /** The end of the vertical lines. The numbers of the axis are below. */
    val bottom: Float
    val height: Float

    init {
        fun measure(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1, density = density)
        fun TextLayoutResult.widthDp() = size.width / density.density
        fun TextLayoutResult.heightDp() = size.height / density.density
        val strong = small.copy(fontWeight = FontWeight.SemiBold)
        labels = card.groups.map { measure(it.label, label) }
        val allTicks = card.ticks.map { measure(it, small) }
        val strips = card.groups.map { group ->
            group.strips.map { strip ->
                strip?.let { Triple(measure(it.lowText, small), measure(it.medianText, strong), measure(it.highText, small)) }
            }
        }
        val numbers = strips.flatten().filterNotNull().flatMap { it.toList() } + allTicks
        val numberWidth = numbers.maxOf { it.widthDp() }
        val numberHeight = numbers.maxOf { it.heightDp() }
        // Room for the numbers beside a strip that reaches to the end of the axis.
        left = (if (isAlone) labels.maxOf { it.widthDp() } + LABEL_GAP else MARK_WIDTH + LABEL_GAP) + numberWidth + NUMBER_GAP
        right = width - numberWidth - NUMBER_GAP
        val room = card.axis.ticks.map { x(card.axis.part(it)) }.zipWithNext { a, b -> b - a }.minOrNull() ?: Float.MAX_VALUE
        val isTight = allTicks.maxOf { it.widthDp() } + TICK_GAP > room
        ticks = allTicks.mapIndexed { index, tick -> tick.takeIf { !isTight || index % 2 == 0 } }
        var top = 0f
        val labelTops = mutableListOf<Float>()
        val rows = mutableListOf<Row?>()
        strips.forEachIndexed { group, its ->
            if (!isAlone) {
                labelTops += top
                top += labels[group].heightDp() + 4
            }
            its.forEach { texts ->
                val middle = top + numberHeight + BAR_HEIGHT / 2
                if (isAlone) labelTops += middle - labels[group].heightDp() / 2
                rows += texts?.let { (low, median, high) -> Row(middle, low, median, high) }
                top = middle + BAR_HEIGHT / 2 + ROW_GAP
            }
            if (!isAlone) top += ROW_GAP
        }
        this.labelTops = labelTops
        this.rows = rows
        bottom = top - (if (isAlone) 0f else ROW_GAP)
        height = bottom + 2 + numberHeight
    }

    fun x(part: Float): Float = left + part * (right - left)

    companion object {
        const val BAR_HEIGHT = 10f
        const val NUMBER_GAP = 6f
        private const val LABEL_GAP = 10f
        private const val TICK_GAP = 4f
        private const val ROW_GAP = 8f
    }
}

private fun DrawScope.drawStrips(
    picture: StripPicture,
    places: List<PlaceKey>,
    positions: List<GlidingStrip>,
    colors: AppColors,
    climate: ClimateColors,
) {
    val halfBar = StripPicture.BAR_HEIGHT / 2
    val card = picture.card
    card.axis.ticks.zip(picture.ticks) { tick, text ->
        if (text == null) return@zip
        val x = picture.x(card.axis.part(tick)).dp.toPx()
        drawLine(colors.divider, Offset(x, 0f), Offset(x, picture.bottom.dp.toPx()), 1.dp.toPx())
        drawText(text, colors.textTertiary, Offset(x - text.size.width / 2f, size.height - text.size.height))
    }
    picture.labels.zip(picture.labelTops) { text, top -> drawText(text, colors.textSecondary, Offset(0f, top.dp.toPx())) }
    val texts = mutableListOf<Triple<TextLayoutResult, Offset, Color>>()
    picture.rows.forEachIndexed { index, row ->
        if (row == null) return@forEachIndexed
        val slot = places[index % places.size].slot
        val color = slot?.let(climate.places::get) ?: colors.temperature
        val low = picture.x(positions[index].low())
        val high = maxOf(picture.x(positions[index].high()), low + 2)
        val median = picture.x(positions[index].median()).coerceIn(low, high)
        fun number(text: TextLayoutResult, x: Float, y: Float, isStrong: Boolean) {
            // No line of the scale goes through a number.
            drawRect(colors.surface, Offset(x, y), text.size.toSize())
            texts += Triple(text, Offset(x, y), if (isStrong) colors.textPrimary else colors.textSecondary)
        }
        val beside = row.middle.dp.toPx()
        number(row.low, (low - StripPicture.NUMBER_GAP).dp.toPx() - row.low.size.width, beside - row.low.size.height / 2f, isStrong = false)
        number(row.high, (high + StripPicture.NUMBER_GAP).dp.toPx(), beside - row.high.size.height / 2f, isStrong = false)
        val above = (row.middle - halfBar - 1).dp.toPx() - row.median.size.height
        number(row.median, median.dp.toPx() - row.median.size.width / 2f, above, isStrong = true)
        scale(density, pivot = Offset.Zero) {
            if (!picture.isAlone) drawMark(color, placeStroke(slot), Offset(0f, row.middle))
            drawRoundRect(color, Offset(low, row.middle - halfBar), Size(high - low, 2 * halfBar), CornerRadius(halfBar))
            drawLine(colors.surface, Offset(median, row.middle - halfBar), Offset(median, row.middle + halfBar), 2.5f)
        }
    }
    // At the end, because the numbers of a short strip are so close together that one would hide a part of the other.
    for ((text, position, color) in texts) drawText(text, color, position)
}
