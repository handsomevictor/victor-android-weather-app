package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.AppTheme

/** The colours that only the climate pages need. The values live in res/values/theme_tokens.xml. */
@Immutable
data class ClimateColors(val places: List<Color>, val cold: Color, val mild: Color, val warm: Color) {
    /** @param part from 0 for the coldest day to 1 for the warmest. Warmer is brighter in the dark theme, and darker in the light one. */
    fun day(part: Float): Color = if (part < 0.5f) lerp(cold, mild, part * 2) else lerp(mild, warm, part * 2 - 1)
}

@Composable
fun climateColors(): ClimateColors {
    val ids = if (AppTheme.colors.isDark) DARK else LIGHT
    val colors = ids.map { colorResource(it) }
    return remember(colors) { ClimateColors(colors.take(3), colors[3], colors[4], colors[5]) }
}

private val DARK = listOf(
    R.color.dark_climate_first, R.color.dark_climate_second, R.color.dark_climate_third,
    R.color.dark_climate_cold, R.color.dark_climate_mild, R.color.dark_climate_warm,
)
private val LIGHT = listOf(
    R.color.light_climate_first, R.color.light_climate_second, R.color.light_climate_third,
    R.color.light_climate_cold, R.color.light_climate_mild, R.color.light_climate_warm,
)

/** Solid, dashed and dotted, so that nobody has to tell the places apart by colour. All sizes in dp. */
internal fun placeStroke(slot: Int?): Stroke = STROKES[slot ?: 0]

private val STROKES by lazy {
    listOf(
        Stroke(LINE_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round),
        Stroke(LINE_WIDTH, cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 4f))),
        // Dashes without a length and with round ends are dots.
        Stroke(DOT_WIDTH, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, 5.2f))),
    )
}

/** A piece of the line of a place. Stands beside its name. */
@Composable
fun PlaceMark(slot: Int, modifier: Modifier = Modifier) {
    val color = climateColors().places[slot]
    Canvas(modifier.size(MARK_WIDTH.dp, MARK_HEIGHT.dp)) {
        scale(density, pivot = Offset.Zero) { drawMark(color, placeStroke(slot), Offset(0f, MARK_HEIGHT / 2)) }
    }
}

/** In dp. @param start the left end, in the middle of the line. */
internal fun DrawScope.drawMark(color: Color, stroke: Stroke, start: Offset, alpha: Float = 1f) {
    // Round ends reach over the end of the line.
    val inset = if (stroke.cap == StrokeCap.Round) stroke.width / 2 else 0f
    val end = Offset(start.x + MARK_WIDTH - inset, start.y)
    drawLine(color, Offset(start.x + inset, start.y), end, stroke.width, stroke.cap, stroke.pathEffect, alpha)
}

/**
 * A bar of a place, with the look that belongs to its line: filled for a solid one, stripes for dashes, and hollow for
 * dots. All of them have the full colour, because a pale one is hard to see. In dp.
 */
internal fun DrawScope.drawPlaceBar(color: Color, slot: Int?, topLeft: Offset, size: Size, alpha: Float = 1f) {
    val corner = minOf(size.width / 2, size.height / 2, BAR_CORNER)
    val line = minOf(HOLLOW_LINE, size.width * 0.3f)
    when {
        slot == STRIPED -> {
            // Down from the top, so that the bar always ends with a stripe at its value.
            val x = topLeft.x + size.width / 2
            drawLine(color, Offset(x, topLeft.y), Offset(x, topLeft.y + size.height), size.width, pathEffect = STRIPES, alpha = alpha)
        }
        slot == HOLLOW && size.height > 2 * line -> drawRoundRect(
            color, topLeft + Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
            CornerRadius((corner - line / 2).coerceAtLeast(0f)), Stroke(line), alpha,
        )
        else -> drawRoundRect(color, topLeft, size, CornerRadius(corner), alpha = alpha)
    }
}

private const val STRIPED = 1
private const val HOLLOW = 2
private const val BAR_CORNER = 3f
private const val HOLLOW_LINE = 1.5f
private val STRIPES by lazy { PathEffect.dashPathEffect(floatArrayOf(3f, 2f)) }

/** The small bar beside a name, in the middle of the room for a piece of a line. In dp. */
internal fun DrawScope.drawBarMark(color: Color, slot: Int?, start: Offset, alpha: Float = 1f) {
    val size = Size(8f, 13f)
    drawPlaceBar(color, slot, Offset(start.x + (MARK_WIDTH - size.width) / 2, start.y - size.height / 2), size, alpha)
}

private const val LINE_WIDTH = 2.5f
private const val DOT_WIDTH = 3.2f

/** Two dashes with their gap, or four dots. */
internal const val MARK_WIDTH = 20f
private const val MARK_HEIGHT = 8f
