package io.github.handsomevictor.weather.ui.weather

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.CHART_HOURS
import io.github.handsomevictor.weather.domain.ChartGeometry
import io.github.handsomevictor.weather.domain.chartGeometry
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.horizontalScrollAlone
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min

/** The rain sentence and the chart. The chart scrolls to 48 hours, the first 8 are visible. */
@Composable
fun HoursCard(card: HoursCard, drawChart: Boolean, onChartShown: () -> Unit, modifier: Modifier = Modifier) {
    WeatherCard(stringResource(R.string.hours_title), modifier) {
        card.rain?.let { rain ->
            Row(
                Modifier.padding(horizontal = Dimens.cardPadding),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(rain.icon), contentDescription = null, Modifier.size(15.dp),
                    tint = if (rain.isWet) AppTheme.colors.rain else AppTheme.colors.textSecondary,
                )
                WholeWords(rain.text, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
            }
        }
        ChartLegend(card.barName)
        HoursChart(card, drawChart, onChartShown)
    }
}

/** What the line and the bars are. A screen reader does not need it: it hears both in the description of the chart. */
@Composable
private fun ChartLegend(barName: String) {
    val colors = AppTheme.colors
    FlowRow(
        Modifier.padding(horizontal = Dimens.cardPadding).semantics { hideFromAccessibility() },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LegendEntry(stringResource(R.string.chart_temperature)) {
            Canvas(Modifier.size(16.dp, 8.dp)) {
                drawLine(colors.temperature, Offset(0f, center.y), Offset(size.width, center.y), ChartGeometry.LINE_WIDTH.dp.toPx(), StrokeCap.Round)
                drawCircle(colors.temperature, ChartGeometry.DOT_RADIUS.dp.toPx())
            }
        }
        LegendEntry(barName) {
            Canvas(Modifier.size(8.dp, 10.dp)) { drawRoundRect(colors.rain, cornerRadius = CornerRadius(2.dp.toPx())) }
        }
    }
}

@Composable
private fun LegendEntry(name: String, sample: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        sample()
        Text(name, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * The whole chart is painted once, and scrolling only moves the picture.
 *
 * @param draw the line is drawn from left to right and the bars grow. Otherwise they are simply there.
 */
@Composable
private fun HoursChart(card: HoursCard, draw: Boolean, onShown: () -> Unit) {
    val colors = AppTheme.colors
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style = MaterialTheme.typography.labelSmall
    val cardWidth = LocalWindowInfo.current.containerDpSize.width - Dimens.pagePadding * 2
    val target = remember(card, density, measurer, style, cardWidth) { ChartPicture(card, cardWidth.value, density, measurer, style) }

    val scroll = rememberScrollState()
    val reduceMotion = LocalReduceMotion.current
    val drawn = remember { Animatable(if (draw && !reduceMotion) 0f else 1f) }
    LaunchedEffect(Unit) {
        onShown()
        drawn.animateTo(1f, DRAWING)
    }
    LaunchedEffect(scroll) {
        // A finger on the chart wants to see it now.
        snapshotFlow { scroll.isScrollInProgress }.first { it }
        drawn.snapTo(1f)
    }

    // New data fades in over the old one, so that the line does not jump.
    var animated by remember { mutableStateOf(target) }
    var old by remember { mutableStateOf<ChartPicture?>(null) }
    val fade = remember { Animatable(1f) }
    val fading = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(target) {
        if (target === animated) return@LaunchedEffect
        if (!reduceMotion) {
            fade.snapTo(0f)
            old = animated
        }
        animated = target
        if (!reduceMotion) fade.animateTo(1f, fading)
        old = null
    }
    val picture = if (reduceMotion) target else animated

    Canvas(
        Modifier
            .horizontalScrollAlone(scroll)
            .padding(horizontal = SIDE.dp)
            .size(picture.geometry.width.dp, picture.geometry.height.dp)
            .semantics { card.description?.let { contentDescription = it } },
    ) {
        old?.let { drawChart(it, colors, alpha = 1 - fade.value, part = 1f) }
        drawChart(picture, colors, alpha = if (old == null) 1f else fade.value, part = drawn.value)
    }
}

/** Everything that has to be measured for the chart. */
internal class ChartPicture(private val card: HoursCard, val visibleWidth: Float, density: Density, measurer: TextMeasurer, style: TextStyle) {
    val numbers: List<TextLayoutResult?>
    val barNumbers: List<TextLayoutResult?>
    val labels: List<TextLayoutResult>
    val geometry: ChartGeometry

    /** The left ends of the labels in dp. Null for an hour that makes room for the date next to it. */
    val labelStarts: List<Float?>

    /** The numbers stand on these, in dp. */
    val baselines: List<Float?>
    val startsDay: List<Boolean> get() = card.labels.map { it.startsDay }

    init {
        val measured = HashMap<Pair<String, FontWeight>, TextLayoutResult>()
        fun measure(text: String, weight: FontWeight) = measured.getOrPut(text to weight) {
            measurer.measure(text, style.copy(fontWeight = weight), softWrap = false, maxLines = 1, density = density)
        }
        numbers = card.numbers.map { number -> number?.let { measure(it, FontWeight.Bold) } }
        barNumbers = card.barNumbers.map { number -> number?.let { measure(it, FontWeight.Medium) } }
        labels = card.labels.map { measure(it.text, if (it.startsDay) FontWeight.SemiBold else FontWeight.Normal) }

        with(density) {
            fun TextLayoutResult.width() = size.width.toDp().value
            val widths = labels.map { it.width() }
            val widestHour = max(measure(card.widestHour, FontWeight.Normal).width(), widths.filterIndexed { i, _ -> !card.labels[i].startsDay }.max())
            val widest = max(widestHour, (numbers + barNumbers).filterNotNull().maxOfOrNull { it.width() } ?: 0f)
            val textSize = style.fontSize.toDp().value
            // A date is wider than an hour. The hours next to it make room, because the chart must not get wider for one text a day.
            // Only "Now" never goes away.
            val besideNow = if (card.labels.getOrNull(1)?.startsDay == true) (widths[0] + widths[1]) / 2 else 0f
            val narrowest = max(widest, besideNow) + LABEL_GAP
            // The ninth hour is cut in half at the edge of the card. That shows that there is more. With large letters it is an earlier one.
            val room = visibleWidth - SIDE - MARGIN
            val hoursInRoom = min(max(CHART_HOURS, (room / WIDEST_STEP).toInt()), (room / narrowest).toInt())
            val step = if (hoursInRoom > 0) room / hoursInRoom else narrowest
            val moreText = max(0f, textSize - 11)
            geometry = chartGeometry(
                card.hours, width = 2 * MARGIN + step * (card.hours.size - 1).coerceAtLeast(1), height = CHART_HEIGHT + 3 * moreText,
                slotCount = card.hours.size.coerceAtLeast(2), textSize = textSize, barText = BAR_TEXT + moreText, moreLine = MORE_LINE,
                smallestRange = SMALLEST_RANGE,
            )
            baselines = geometry.slots.zip(numbers) { slot, number -> number?.let { geometry.numberBaseline(slot, it.width()) } }
            val important = card.labels.indices.filter { it == 0 || card.labels[it].startsDay }.toSet()
            // Half a dp less, because the step is exactly as wide as the widest text needs.
            labelStarts = geometry.labelStarts(widths, important, widestHour, gap = LABEL_GAP - 0.5f, overhang = SIDE - 2)
        }
    }
}

private fun DrawScope.drawChart(chart: ChartPicture, colors: AppColors, alpha: Float, part: Float) {
    val geometry = chart.geometry
    scale(density, pivot = Offset.Zero) {
        for (slot in geometry.slots) {
            val height = (geometry.baseline - (slot.barTop ?: continue)) * part
            drawRoundRect(
                colors.rain, Offset(slot.x - geometry.barWidth / 2, geometry.baseline - height), Size(geometry.barWidth, height),
                CornerRadius(ChartGeometry.BAR_RADIUS), alpha = alpha,
            )
        }
        clipRect(left = 0f, top = 0f, right = if (part < 1) chart.visibleWidth * part else geometry.width, bottom = geometry.height) {
            // Straight pieces, and not one path: Android would draw that with the processor, in every frame in which the page moves. The dots
            // are wider than the line, so nobody sees where two pieces meet.
            geometry.slots.zipWithNext { from, to ->
                val start = Offset(from.x, from.temperatureY ?: return@zipWithNext)
                drawLine(colors.temperature, start, Offset(to.x, to.temperatureY ?: return@zipWithNext), ChartGeometry.LINE_WIDTH, alpha = alpha)
            }
            for (slot in geometry.slots) slot.temperatureY?.let { drawCircle(colors.temperature, ChartGeometry.DOT_RADIUS, Offset(slot.x, it), alpha) }
        }
    }
    fun draw(text: TextLayoutResult, start: Float, baseline: Float, color: Color, alpha: Float) =
        drawText(text, color, Offset(start, baseline.dp.toPx() - text.firstBaseline), alpha)
    geometry.slots.forEachIndexed { index, slot ->
        fun centred(text: TextLayoutResult) = slot.x.dp.toPx() - text.size.width / 2f
        chart.numbers[index]?.let { number -> chart.baselines[index]?.let { draw(number, centred(number), it, colors.textPrimary, alpha) } }
        // It comes up together with its bar.
        chart.barNumbers[index]?.let { number ->
            geometry.barTextBaseline(slot)?.let { draw(number, centred(number), geometry.baseline - (geometry.baseline - it) * part, colors.rain, alpha * part) }
        }
        val label = chart.labels[index]
        chart.labelStarts[index]?.let {
            draw(label, it.dp.toPx(), geometry.labelBaseline, if (chart.startsDay[index]) colors.textPrimary else colors.textSecondary, alpha)
        }
    }
}

/** Around the chart in dp. The first hour is then 26 dp from the edge of the card, as in the design. */
private const val SIDE = 10f

/** Inside of the chart, see [chartGeometry]. */
private const val MARGIN = 16f
private const val WIDEST_STEP = 52f

/** Between the numbers above the highest bars and the line. */
private const val BAR_TEXT = 3f

/** The line is 28 dp high in the design of the widgets, where there is little room. Here it is 118 dp, so that one sees every degree. */
private const val MORE_LINE = 90f

/** In degrees. With a line this high, three degrees would look like a storm. */
private const val SMALLEST_RANGE = 5.0

/** With the smallest text. Also the height of the skeleton. */
internal const val CHART_HEIGHT = 106f + BAR_TEXT + MORE_LINE

/** At least so much space between two texts below the chart. */
private const val LABEL_GAP = 5f

/** About 400 ms. */
private val DRAWING = spring<Float>(dampingRatio = 1f, stiffness = 275f)
