package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.climate.BarPlot
import io.github.handsomevictor.weather.domain.climate.MONTHS
import io.github.handsomevictor.weather.domain.climate.YearPlot
import io.github.handsomevictor.weather.domain.climate.barPlot
import io.github.handsomevictor.weather.domain.climate.monthOfDay
import io.github.handsomevictor.weather.ui.components.asNameParts
import io.github.handsomevictor.weather.ui.components.fittingSize
import io.github.handsomevictor.weather.ui.components.withNameParts
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.weather.WeatherCard
import kotlin.math.max
import kotlin.math.roundToInt

internal enum class YearChartKind { Lines, Bars }

/**
 * A chart from January to December, with one line or one row of bars for each place.
 *
 * @param draw the lines are drawn from left to right and the bars grow. Otherwise they are simply there.
 * @param onOpenMonth from 1 to 12.
 */
@Composable
internal fun YearChartCard(
    title: String,
    hint: String,
    chart: YearChart,
    places: List<PlaceKey>,
    kind: YearChartKind,
    draw: Boolean,
    onOpenMonth: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    WeatherCard(title, modifier) {
        BoxWithConstraints(Modifier.padding(horizontal = Dimens.cardPadding)) {
            val density = LocalDensity.current
            val measurer = rememberTextMeasurer(cacheSize = 0)
            val styles = MaterialTheme.typography.run { ChartStyles(axis = labelSmall, label = labelMedium, value = bodyMedium) }
            val months = ChartMonths(
                stringArrayResource(R.array.climate_months_short).toList(), stringArrayResource(R.array.climate_months_narrow).toList(),
            )
            val picture = remember(chart, places, kind, maxWidth, density, measurer, styles, months) {
                YearPicture(chart, places, kind, maxWidth.value, density, measurer, styles, months)
            }
            YearChartPicture(picture, draw, onOpenMonth)
        }
        Text(
            hint, Modifier.padding(horizontal = Dimens.cardPadding),
            color = AppTheme.colors.textTertiary, style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun YearChartPicture(picture: YearPicture, draw: Boolean, onOpenMonth: (Int) -> Unit) {
    val colors = AppTheme.colors
    val climate = climateColors()
    val reduceMotion = LocalReduceMotion.current
    val finger = rememberFinger()
    val measurer = rememberTextMeasurer(cacheSize = 16)

    val drawn = remember { Animatable(if (draw && !reduceMotion) 0f else 1f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, DRAWING) }

    // Another place fades in over the old picture, so that the lines do not jump.
    var animated by remember { mutableStateOf(picture) }
    var old by remember { mutableStateOf<YearPicture?>(null) }
    val fade = remember { Animatable(1f) }
    val fading = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(picture) {
        if (picture === animated) return@LaunchedEffect
        if (!reduceMotion) {
            fade.snapTo(0f)
            old = animated
        }
        animated = picture
        if (!reduceMotion) fade.animateTo(1f, fading)
        old = null
    }
    val shown = if (reduceMotion) picture else animated

    val size = Modifier.size(picture.width.dp, picture.height.dp)
    Box(size) {
        // The month under the finger, behind the lines.
        Canvas(size) {
            val alpha = finger.alpha
            if (alpha > 0) scale(density, pivot = Offset.Zero) { drawMonth(picture, picture.monthAt(finger.x / density), colors, alpha) }
        }
        // Kept as a picture of its own, so that the moving finger does not paint hundreds of points again.
        Canvas(size.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            // Another place needs another line above the chart. The old lines go down with the new ones.
            fun down(from: YearPicture) = (picture.readout.height - from.readout.height).dp.toPx()
            old?.let { translate(top = down(it)) { drawYear(it, colors, climate, alpha = 1 - fade.value, part = 1f) } }
            val alpha = if (old == null) 1f else fade.value
            translate(top = down(shown)) { drawYear(shown, colors, climate, alpha, part = drawn.value) }
        }
        Canvas(size) { drawReadout(picture, finger, measurer, colors, climate) }
        val currentPicture by rememberUpdatedState(picture)
        val openMonth by rememberUpdatedState(onOpenMonth)
        Box(
            Modifier.offset(y = picture.readout.height.dp).size(picture.width.dp, (picture.height - picture.readout.height).dp)
                .yearSemantics(picture, onOpenMonth)
                .pointerInput(finger) { follow(finger) { x -> openMonth(currentPicture.monthAt(x / density) + 1) } },
        )
    }
}

/** For a screen reader the chart is a slider that goes from month to month. A double tap opens the month. */
@Composable
private fun Modifier.yearSemantics(picture: YearPicture, onOpenMonth: (Int) -> Unit): Modifier {
    var month by rememberSaveable { mutableIntStateOf(0) }
    val names = stringArrayResource(R.array.climate_months)
    val open = stringResource(R.string.climate_open_month, names[month])
    return semantics {
        contentDescription = picture.chart.description
        stateDescription = picture.chart.months[month]
        progressBarRangeInfo = ProgressBarRangeInfo(month.toFloat(), 0f..(MONTHS - 1).toFloat(), steps = MONTHS - 2)
        setProgress { target ->
            val next = target.roundToInt().coerceIn(0, MONTHS - 1)
            (next != month).also { month = next }
        }
        onClick(open) {
            onOpenMonth(month + 1)
            true
        }
    }
}

internal data class ChartStyles(val axis: TextStyle, val label: TextStyle, val value: TextStyle)

/** The names of the months below the chart. The narrow ones are used when there is no room for the others. */
private data class ChartMonths(val short: List<String>, val narrow: List<String>)

/** Everything of a chart that does not depend on the finger, measured and ready to be drawn. All sizes in dp, except for texts. */
private class YearPicture(
    val chart: YearChart,
    val places: List<PlaceKey>,
    val kind: YearChartKind,
    val width: Float,
    density: Density,
    measurer: TextMeasurer,
    styles: ChartStyles,
    names: ChartMonths,
) {
    val readout = Readout(chart, places, width, density, measurer, styles)
    val ticks: List<TextLayoutResult>
    /** Every second one is null when there is no room for all of them. */
    val months: List<TextLayoutResult?>
    val plot: YearPlot
    val bars: BarPlot
    val height: Float
    val lines: List<Path>

    init {
        fun measure(text: String) = measurer.measure(text, styles.axis, softWrap = false, maxLines = 1, density = density)
        ticks = chart.ticks.map { measure(it) }
        val left = density.toDp(ticks.maxOf { it.size.width }) + AXIS_GAP
        val top = readout.height + READOUT_GAP
        val bottom = top + PLOT_HEIGHT
        plot = YearPlot(left, top, width, bottom, chart.axis)
        bars = barPlot(left, top, width, bottom, chart.axis, places.size)
        val short = names.short.map { measure(it) }
        fun fits(names: List<TextLayoutResult>) = density.toDp(names.maxOf { it.size.width }) + 3 <= plot.width / MONTHS
        val shown = if (fits(short)) short else names.narrow.map { measure(it) }
        months = if (fits(shown)) shown else shown.mapIndexed { month, name -> name.takeIf { month % 2 == 0 } }
        height = bottom + MONTHS_GAP + density.toDp(ticks.maxOf { it.size.height })
        lines = if (kind == YearChartKind.Lines) chart.series.map(::line) else emptyList()
    }

    private fun line(series: YearSeries) = Path().apply {
        var isDrawing = false
        series.values.forEachIndexed { day, value ->
            if (value != null) if (isDrawing) lineTo(plot.x(day), plot.y(value)) else moveTo(plot.x(day), plot.y(value))
            isDrawing = value != null
        }
    }

    /** Which value is at [x]. */
    fun stepAt(x: Float): Int = if (kind == YearChartKind.Lines) plot.dayAt(x) else bars.monthAt(x)

    fun monthAt(x: Float): Int = if (kind == YearChartKind.Lines) monthOfDay(plot.dayAt(x)) else bars.monthAt(x)

    fun monthMiddle(month: Int): Float = if (kind == YearChartKind.Lines) plot.monthMiddle(month) else bars.monthMiddle(month)

    fun monthEdges(month: Int): ClosedFloatingPointRange<Float> =
        if (kind == YearChartKind.Lines) plot.monthStart(month)..plot.monthStart(month + 1)
        else (bars.monthMiddle(month) - bars.monthWidth / 2).let { it..it + bars.monthWidth }

    /** Where the line for a finger at [x] is. It stays on the chart, and a line chart has no place between two days. */
    fun lineAt(x: Float): Float = if (kind == YearChartKind.Lines) plot.x(plot.dayAt(x)) else x.coerceIn(plot.left, plot.right)

    companion object {
        /** Between the numbers beside the chart and its lines. */
        const val AXIS_GAP = 6f
        private const val READOUT_GAP = 12f
        private const val PLOT_HEIGHT = 176f
        private const val MONTHS_GAP = 6f
    }
}

/**
 * The names of the places and their values. Without a finger these are the ones of the whole year, at the left
 * edge. With a finger they are the ones below it, and they move with it.
 */
internal class Readout(
    private val chart: YearChart,
    places: List<PlaceKey>,
    room: Float,
    density: Density,
    measurer: TextMeasurer,
    styles: ChartStyles,
) {
    val labelStyle = styles.label
    val valueStyle = styles.value

    /** The letters are smaller when a word of a name is wider than all of the room. */
    val names: List<TextLayoutResult?>

    /** The top of the line of each place, below the label. */
    val tops: List<Float>

    /** With very large letters a name and its value do not fit beside each other. Then the value stands below the name. */
    val isStacked: Boolean
    private val hasNames = places.isComparison
    val nameLeft: Float = if (hasNames) MARK_WIDTH + MARK_GAP else 0f
    val width: Float
    val height: Float

    init {
        fun measure(text: String, style: TextStyle, widest: Int = Constraints.Infinity) =
            measurer.measure(text, style, constraints = Constraints(maxWidth = widest), density = density)
        val values = chart.series.map { series -> (series.texts + series.total).maxBy { it.length } }.map { measure(it, styles.value) }
        val valueWidth = density.toDp(values.maxOf { it.size.width })
        val nameRoom = room - nameLeft - 2 * PADDING
        val roomBeside = nameRoom - VALUE_GAP - valueWidth
        val parts = places.flatMap { it.name.asNameParts() }
        fun widest(size: TextUnit) = parts.maxOf { measure(it, styles.value.copy(fontSize = size)).size.width }
        val largest = styles.value.fontSize
        isStacked = hasNames && density.toDp(widest(largest)) > roomBeside
        names = if (hasNames) {
            val pixels = ((if (isStacked) nameRoom else roomBeside) * density.density).toInt()
            val size = fittingSize(largest, smallest = with(density) { largest.value.dp.toSp() }, pixels, ::widest)
            places.map { measure(it.name.withNameParts(), styles.value.copy(fontSize = size), pixels) }
        } else {
            places.map { null }
        }
        // The longest day of each month, because the names of the months are not equally long.
        val labels = (chart.steps.chunked(30) { days -> days.maxBy { it.length } } + chart.totalLabel).map { measure(it, styles.label) }
        val nameWidth = density.toDp(names.maxOf { it?.size?.width ?: 0 })
        val textWidth = when {
            isStacked -> nameLeft + max(nameWidth, valueWidth)
            hasNames -> nameLeft + nameWidth + VALUE_GAP + valueWidth
            else -> valueWidth
        }
        width = max(density.toDp(labels.maxOf { it.size.width }), textWidth)
        var top = PADDING + density.toDp(labels.maxOf { it.size.height }) + ROW_GAP
        tops = names.mapIndexed { i, name ->
            val lines = (name ?: values[i]).size.height + if (isStacked) values[i].size.height else 0
            top.also { top += density.toDp(lines) + ROW_GAP }
        }
        height = top - ROW_GAP + PADDING
    }

    fun label(step: Int?): String = if (step == null) chart.totalLabel else chart.steps[step]
    fun value(place: Int, step: Int?): String = chart.series[place].let { if (step == null) it.total else it.texts[step] }

    companion object {
        /** Around the texts when they have a background. */
        const val PADDING = 8f
        private const val MARK_GAP = 8f
        private const val VALUE_GAP = 16f
        private const val ROW_GAP = 2f
    }
}

private fun DrawScope.drawYear(picture: YearPicture, colors: AppColors, climate: ClimateColors, alpha: Float, part: Float) {
    val plot = picture.plot
    val axis = picture.chart.axis
    scale(density, pivot = Offset.Zero) {
        for (y in axis.ticks.map(plot::y)) drawLine(colors.divider, Offset(plot.left, y), Offset(plot.right, y), 1f, alpha = alpha)
        clipRect(left = 0f, top = 0f, right = if (part < 1) plot.left + plot.width * part else picture.width, bottom = picture.height) {
            picture.lines.forEachIndexed { place, line ->
                val key = picture.places[place]
                drawPath(line, key.slot?.let(climate.places::get) ?: colors.temperature, alpha, placeStroke(key.slot))
            }
        }
        if (picture.kind == YearChartKind.Bars) drawBars(picture, colors, climate, alpha, part)
    }
    axis.ticks.zip(picture.ticks) { tick, text ->
        val right = (plot.left - YearPicture.AXIS_GAP).dp.toPx()
        drawText(text, colors.textTertiary, Offset(right - text.size.width, plot.y(tick).dp.toPx() - text.size.height / 2f), alpha)
    }
    picture.months.forEachIndexed { month, text ->
        if (text == null) return@forEachIndexed
        val x = picture.monthMiddle(month).dp.toPx() - text.size.width / 2f
        drawText(text, colors.textSecondary, Offset(x, picture.height.dp.toPx() - text.size.height), alpha)
    }
}

private fun DrawScope.drawBars(picture: YearPicture, colors: AppColors, climate: ClimateColors, alpha: Float, part: Float) {
    val bars = picture.bars
    picture.chart.series.forEachIndexed { place, series ->
        val slot = picture.places[place].slot
        val color = slot?.let(climate.places::get) ?: colors.rain
        series.values.forEachIndexed { month, value ->
            val height = bars.barHeight(value ?: 0.0) * part
            drawPlaceBar(color, slot, Offset(bars.barLeft(month, place), bars.bottom - height), Size(bars.barWidth, height), alpha)
        }
    }
}

private fun DrawScope.drawMonth(picture: YearPicture, month: Int, colors: AppColors, alpha: Float) {
    val edges = picture.monthEdges(month)
    val size = Size(edges.endInclusive - edges.start, picture.plot.bottom - picture.plot.top)
    drawRect(colors.divider, Offset(edges.start, picture.plot.top), size, alpha = alpha * 0.6f)
}

/** The values, and with a finger also its line and a dot on each curve. */
private fun DrawScope.drawReadout(picture: YearPicture, finger: Finger, measurer: TextMeasurer, colors: AppColors, climate: ClimateColors) {
    val shown = finger.alpha
    if (shown < 1) drawValues(picture, null, 0f, 1 - shown, measurer, colors, climate)
    if (shown <= 0) return

    val step = picture.stepAt(finger.x / density)
    val x = picture.lineAt(finger.x / density)
    val readout = picture.readout
    val padding = Readout.PADDING
    val left = (x - readout.width / 2).coerceIn(padding, max(padding, picture.width - readout.width - padding))
    scale(density, pivot = Offset.Zero) {
        drawLine(colors.textSecondary, Offset(x, readout.height), Offset(x, picture.plot.bottom), 1.5f, alpha = shown)
        val size = Size(readout.width + 2 * padding, readout.height)
        drawRoundRect(colors.divider, Offset(left - padding, 0f), size, CornerRadius(12f), alpha = shown)
        if (picture.kind == YearChartKind.Lines) {
            picture.chart.series.forEachIndexed { place, series ->
                val center = Offset(x, picture.plot.y(series.values[step] ?: return@forEachIndexed))
                drawCircle(colors.surface, 6f, center, alpha = shown)
                drawCircle(picture.places[place].slot?.let(climate.places::get) ?: colors.temperature, 4f, center, alpha = shown)
            }
        }
    }
    drawValues(picture, step, left, shown, measurer, colors, climate)
}

/** @param step null for the values of the whole year. @param left in dp. */
private fun DrawScope.drawValues(
    picture: YearPicture,
    step: Int?,
    left: Float,
    alpha: Float,
    measurer: TextMeasurer,
    colors: AppColors,
    climate: ClimateColors,
) {
    val readout = picture.readout
    fun text(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1)
    drawText(text(readout.label(step), readout.labelStyle), colors.textSecondary, Offset(left.dp.toPx(), Readout.PADDING.dp.toPx()), alpha)
    readout.tops.forEachIndexed { place, top ->
        val value = text(readout.value(place, step), readout.valueStyle)
        val name = readout.names[place]
        val y = top.dp.toPx()
        if (name == null) {
            drawText(value, colors.textPrimary, Offset(left.dp.toPx(), y), alpha)
        } else {
            val slot = picture.places[place].slot ?: 0
            // Beside the first line of a name that needs two.
            val middle = top + (name.getLineBottom(0) - name.getLineTop(0)).toDp().value / 2
            scale(density, pivot = Offset.Zero) {
                val color = climate.places[slot]
                val start = Offset(left, middle)
                when (picture.kind) {
                    YearChartKind.Lines -> drawMark(color, placeStroke(slot), start, alpha)
                    YearChartKind.Bars -> drawBarMark(color, slot, start, alpha)
                }
            }
            drawText(name, colors.textPrimary, Offset((left + readout.nameLeft).dp.toPx(), y), alpha)
            val position = if (readout.isStacked) {
                Offset((left + readout.nameLeft).dp.toPx(), y + name.size.height)
            } else {
                // Both stand on the same line. Chinese letters are taller than numbers.
                Offset((left + readout.width).dp.toPx() - value.size.width, y + name.firstBaseline - value.firstBaseline)
            }
            drawText(value, colors.textPrimary, position, alpha)
        }
    }
}

private fun Density.toDp(pixels: Int): Float = pixels / density

/** About 400 ms, as on the weather page. */
private val DRAWING = spring<Float>(dampingRatio = 1f, stiffness = 275f)
