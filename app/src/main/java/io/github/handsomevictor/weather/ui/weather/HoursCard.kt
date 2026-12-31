package io.github.handsomevictor.weather.ui.weather

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import io.github.handsomevictor.weather.domain.CHART_MARGIN
import io.github.handsomevictor.weather.domain.ChartGeometry
import io.github.handsomevictor.weather.domain.TemperatureScale
import io.github.handsomevictor.weather.domain.chartGeometry
import io.github.handsomevictor.weather.domain.temperatureScale
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.horizontalScrollAlone
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The rain sentence and two charts, the temperatures and the rain. They scroll together to 48 hours, the first 8 are visible. */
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
        ChartName(stringResource(R.string.chart_temperature), Modifier.padding(horizontal = Dimens.cardPadding)) { colors ->
            drawLine(colors.temperature, Offset(0f, center.y), Offset(size.width, center.y), ChartGeometry.LINE_WIDTH.dp.toPx(), StrokeCap.Round)
            drawCircle(colors.temperature, ChartGeometry.DOT_RADIUS.dp.toPx())
        }
        HoursChart(card, drawChart, onChartShown)
    }
}

/**
 * What the line or the bars below it are. A screen reader does not need it: it hears both in the description of the chart.
 *
 * @param sample a small piece of what is meant.
 */
@Composable
private fun ChartName(name: String, modifier: Modifier = Modifier, sample: DrawScope.(AppColors) -> Unit) {
    val colors = AppTheme.colors
    Row(modifier.semantics { hideFromAccessibility() }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        // Equally wide, so that the names stand exactly one below the other.
        Canvas(Modifier.size(16.dp, 10.dp)) { sample(colors) }
        Text(name, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
    }
}

/**
 * Scrolling only moves the picture. When other hours come onto the screen, the line follows slowly to their scale: so one always sees how
 * much warmer it gets, and the line is never far away from the bars.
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
    var oldScale by remember { mutableStateOf(target.scaleFrom(0)) }
    val fade = remember { Animatable(1f) }
    val fading = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val step = with(density) { target.step.dp.toPx() }
    val firstHour by remember(step) { derivedStateOf { (scroll.value / step).roundToInt() } }
    val scale = remember { Animatable(target.scaleFrom(firstHour), ScaleConverter) }
    LaunchedEffect(target) {
        if (target === animated) return@LaunchedEffect
        if (!reduceMotion) {
            fade.snapTo(0f)
            oldScale = scale.value
            old = animated
        }
        scale.snapTo(target.scaleFrom(firstHour))
        animated = target
        if (!reduceMotion) fade.animateTo(1f, fading)
        old = null
    }
    val picture = if (reduceMotion) target else animated
    LaunchedEffect(picture, reduceMotion) {
        snapshotFlow { picture.scaleFrom(firstHour) }.collectLatest { if (reduceMotion) scale.snapTo(it) else scale.animateTo(it, FOLLOWING) }
    }

    Box {
        Canvas(
            Modifier
                .horizontalScrollAlone(scroll)
                .padding(horizontal = SIDE.dp)
                .size(picture.geometry.width.dp, picture.geometry.height.dp)
                .semantics { card.description?.let { contentDescription = it } },
        ) {
            old?.let { drawChart(it, oldScale, colors, alpha = 1 - fade.value, part = 1f) }
            drawChart(picture, scale.value, colors, alpha = if (old == null) 1f else fade.value, part = drawn.value)
        }
        // It stays while the hours move.
        ChartName(card.barName, Modifier.padding(start = Dimens.cardPadding, top = picture.geometry.nameTop.dp)) { colors ->
            val bar = Size(8.dp.toPx(), size.height)
            drawRoundRect(colors.rain, Offset(center.x - bar.width / 2, 0f), bar, CornerRadius(2.dp.toPx()))
        }
    }
}

private val ScaleConverter = TwoWayConverter<TemperatureScale, AnimationVector2D>({ AnimationVector2D(it.top, it.bottom) }, { TemperatureScale(it.v1, it.v2) })

/** Everything that has to be measured for the chart. */
internal class ChartPicture(private val card: HoursCard, val visibleWidth: Float, density: Density, measurer: TextMeasurer, style: TextStyle) {
    val numbers: List<TextLayoutResult?>
    val barNumbers: List<TextLayoutResult?>
    val labels: List<TextLayoutResult>
    val geometry: ChartGeometry

    /** From one hour to the next, in dp. */
    val step: Float
    private val hoursOnScreen: Int

    /** The left ends of the labels in dp. Null for an hour that makes room for the date next to it. */
    val labelStarts: List<Float?>

    /** How wide the numbers are, in dp. */
    val numberWidths: List<Float>
    val startsDay: List<Boolean> get() = card.labels.map { it.startsDay }

    /** For the hours on the screen, when this one is the first of them. */
    fun scaleFrom(hour: Int): TemperatureScale {
        val first = hour.coerceIn(0, (card.hours.size - hoursOnScreen).coerceAtLeast(0))
        return temperatureScale(card.hours.subList(first, (first + hoursOnScreen).coerceAtMost(card.hours.size)))
    }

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
            val room = visibleWidth - SIDE - CHART_MARGIN
            val hoursInRoom = min(max(CHART_HOURS, (room / WIDEST_STEP).toInt()), (room / narrowest).toInt())
            step = if (hoursInRoom > 0) room / hoursInRoom else narrowest
            // The one that is cut in half counts, too.
            hoursOnScreen = hoursInRoom.coerceAtLeast(0) + 1
            val nameHeight = measure(card.barName, FontWeight.Normal).size.height.toDp().value
            geometry = chartGeometry(card.hours, step, textSize, nameHeight)
            numberWidths = numbers.map { it?.width() ?: 0f }
            val important = card.labels.indices.filter { it == 0 || card.labels[it].startsDay }.toSet()
            // Half a dp less, because the step is exactly as wide as the widest text needs.
            labelStarts = geometry.labelStarts(widths, important, widestHour, gap = LABEL_GAP - 0.5f, overhang = SIDE - 2)
        }
    }
}

private fun DrawScope.drawChart(chart: ChartPicture, temperatures: TemperatureScale, colors: AppColors, alpha: Float, part: Float) {
    val geometry = chart.geometry.on(temperatures)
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
        chart.numbers[index]?.let { number -> geometry.numberBaseline(index, chart.numberWidths[index])?.let { draw(number, centred(number), it, colors.textPrimary, alpha) } }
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

private const val WIDEST_STEP = 52f

/** With the smallest text. Also the height of the skeleton. */
internal const val CHART_HEIGHT = 196f

/** At least so much space between two texts below the chart. */
private const val LABEL_GAP = 5f

/** About 400 ms. */
private val DRAWING = spring<Float>(dampingRatio = 1f, stiffness = 275f)

/** Slow enough to follow with the eyes. */
private val FOLLOWING = spring<TemperatureScale>(dampingRatio = 1f, stiffness = 120f)
