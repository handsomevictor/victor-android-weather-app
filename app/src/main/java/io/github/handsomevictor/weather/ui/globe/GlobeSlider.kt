package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where a day begins. @param position from 0 to 1. */
@Immutable
internal data class DayMark(val name: String, val position: Float)

/**
 * The time of the globe. The slider of Material composes itself again in every frame in which it moves. This one is only drawn again,
 * so nothing disturbs the globe while the time runs. Above the line it says what is over, where this moment is, and what is a forecast.
 *
 * @param now where this moment is, from 0 to 1.
 * @param value the time in words.
 */
@Composable
internal fun GlobeSlider(
    time: GlobeTime, now: Float, days: List<DayMark>, description: String, value: String, modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val names = remember(days, measurer, style) { days.map { measurer.measure(it.name, style, softWrap = false, maxLines = 1) } }
    fun measure(text: String, weight: FontWeight? = null) = measurer.measure(text, style.merge(fontWeight = weight), softWrap = false, maxLines = 1)
    val (pastText, nowText, forecastText) = listOf(R.string.globe_past, R.string.globe_now, R.string.globe_forecast).map { stringResource(it) }
    val words = remember(pastText, nowText, forecastText, measurer, style) {
        Triple(measure(pastText), measure(nowText, FontWeight.Bold), measure(forecastText))
    }
    val textHeight = maxOf(words.second.size.height, names.maxOfOrNull { it.size.height } ?: 0)
    val lineY = with(LocalDensity.current) { textHeight.toDp() } + ABOVE_LINE
    val height = with(LocalDensity.current) { (lineY + BELOW_LINE + textHeight.toDp()).coerceAtLeast(Dimens.touchTarget) }
    var isTouched by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val thumb by animateFloatAsState(if (isTouched) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec())

    Spacer(
        modifier.fillMaxWidth().height(height)
            .semantics {
                contentDescription = description
                stateDescription = value
                val last = time.lastStep
                progressBarRangeInfo = ProgressBarRangeInfo(time.step.toFloat(), 0f..last.toFloat(), steps = (last - 1).coerceAtLeast(0))
                setProgress { time.goTo(it.roundToInt()); true }
            }
            .onKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) time.goTo(time.step + step)
                true
            }
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .pointerInput(time, haptics) { detectTimeGestures(time, haptics) { isTouched = it } }
            .drawBehind {
                val line = lineY.toPx()
                val left = THUMB.toPx()
                val width = size.width - 2 * left
                fun x(share: Float) = left + width * share
                val bar = Size(width, 4.dp.toPx())
                val corner = CornerRadius(bar.height / 2)
                val share = if (time.lastStep == 0) 0f else (time.position / time.lastStep).toFloat()

                drawRoundRect(colors.divider, Offset(left, line - bar.height / 2), bar, corner)
                // How far the chosen time is from this moment.
                drawRoundRect(colors.rain, Offset(x(minOf(now, share)), line - bar.height / 2), Size(width * abs(share - now), bar.height), corner)
                drawRect(colors.textPrimary, Offset(x(now) - 1.dp.toPx(), textHeight.toFloat()), Size(2.dp.toPx(), line - textHeight))
                val (past, moment, forecast) = words
                val nowStart = (x(now) - moment.size.width / 2).coerceIn(0f, maxOf(0f, size.width - moment.size.width))
                drawText(moment, colors.textPrimary, Offset(nowStart, 0f))
                // Without room, or when nothing is over, the word is not needed.
                val gap = 8.dp.toPx()
                if (past.size.width + gap <= nowStart) drawText(past, colors.textSecondary)
                val forecastStart = size.width - forecast.size.width
                if (nowStart + moment.size.width + gap <= forecastStart) drawText(forecast, colors.textSecondary, Offset(forecastStart, 0f))
                val starts = dateStarts(days.map { x(it.position) }, names.map { it.size.width.toFloat() }, size.width, gap = 6.dp.toPx())
                days.forEachIndexed { index, day ->
                    val mark = Offset(x(day.position) - 0.5.dp.toPx(), line + 6.dp.toPx())
                    drawRect(colors.textTertiary, mark, Size(1.dp.toPx(), 5.dp.toPx()))
                    starts[index]?.let { drawText(names[index], colors.textSecondary, Offset(it, line + 12.dp.toPx())) }
                }
                val center = Offset(x(share), line)
                val radius = THUMB.toPx() + 2.dp.toPx() * thumb
                if (isFocused) drawCircle(colors.textPrimary, radius + 3.dp.toPx(), center, style = Stroke(2.dp.toPx()))
                drawCircle(colors.surface, radius + 2.dp.toPx(), center)
                drawCircle(colors.rain, radius, center)
            },
    )
}

/**
 * Where the dates begin: every one, or every second one and so on, so that they never touch and are equally far apart. Null for the others.
 *
 * @param centers of the marks that the dates belong to.
 */
internal fun dateStarts(centers: List<Float>, widths: List<Float>, room: Float, gap: Float): List<Float?> {
    val starts = centers.zip(widths) { center, width -> (center - width / 2).coerceIn(0f, maxOf(0f, room - width)) }
    val step = (1..centers.size).firstOrNull { step ->
        (step until centers.size step step).all { starts[it] >= starts[it - step] + widths[it - step] + gap }
    } ?: 1
    return starts.mapIndexed { index, start -> start.takeIf { index % step == 0 } }
}

/** A tap goes to that time, and the thumb follows a finger. There is a light tick for every step. */
private suspend fun PointerInputScope.detectTimeGestures(time: GlobeTime, haptics: HapticFeedback, onTouched: (Boolean) -> Unit) {
    fun positionAt(x: Float): Double {
        val left = THUMB.toPx()
        return (x - left).toDouble() / (size.width - 2 * left) * time.lastStep
    }

    fun drag(x: Float) {
        val before = time.step
        time.drag(positionAt(x))
        if (time.step != before) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    awaitEachGesture {
        val down = awaitFirstDown()
        onTouched(true)
        try {
            // A finger that moves up or down wants to scroll the card.
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
            val end = currentEvent.changes.first()
            if (start != null) {
                drag(start.position.x)
                horizontalDrag(start.id) {
                    it.consume()
                    drag(it.position.x)
                }
            } else if (!end.pressed && !end.isConsumed && (end.position - down.position).getDistance() < 2 * viewConfiguration.touchSlop) {
                time.goTo(positionAt(down.position.x).roundToInt())
            }
        } finally {
            if (time.isDragged) time.settle()
            onTouched(false)
        }
    }
}

/** From the words to the middle of the line, with room for the thumb. */
private val ABOVE_LINE = 13.dp

/** From the middle of the line to the lower edge without the dates. */
private val BELOW_LINE = 14.dp
private val THUMB = 9.dp
