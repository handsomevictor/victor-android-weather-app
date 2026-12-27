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
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlin.math.roundToInt

/** Where a day begins. @param position from 0 to 1. */
@Immutable
internal data class DayMark(val name: String, val position: Float)

/**
 * The time of the globe. The slider of Material composes itself again in every frame in which it moves. This one is only drawn again,
 * so nothing disturbs the globe while the time runs.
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
    val textHeight = names.maxOfOrNull { it.size.height } ?: 0
    val height = with(LocalDensity.current) { (LINE * 2 + textHeight.toDp()).coerceAtLeast(Dimens.touchTarget) }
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
                val line = LINE.toPx()
                val left = THUMB.toPx()
                val width = size.width - 2 * left
                fun x(share: Float) = left + width * share
                val bar = Size(width, 4.dp.toPx())
                val corner = CornerRadius(bar.height / 2)
                val share = if (time.lastStep == 0) 0f else (time.position / time.lastStep).toFloat()

                drawRoundRect(colors.divider, Offset(left, line - bar.height / 2), bar, corner)
                drawRoundRect(colors.rain, Offset(left, line - bar.height / 2), Size(width * share, bar.height), corner)
                // Now: a small dot above the line. It stays visible next to the thumb.
                drawCircle(colors.textSecondary, 2.dp.toPx(), Offset(x(now), line - 12.dp.toPx()))
                var end = 0f
                days.forEachIndexed { index, day ->
                    val text = names[index]
                    val mark = Offset(x(day.position) - 0.5.dp.toPx(), line + 6.dp.toPx())
                    drawRect(colors.textTertiary, mark, Size(1.dp.toPx(), 5.dp.toPx()))
                    val start = (x(day.position) - text.size.width / 2).coerceIn(0f, maxOf(0f, size.width - text.size.width))
                    if (start >= end) drawText(text, colors.textSecondary, Offset(start, line + 12.dp.toPx()))
                    end = maxOf(end, start + text.size.width + 6.dp.toPx())
                }
                val center = Offset(x(share), line)
                val radius = THUMB.toPx() + 2.dp.toPx() * thumb
                if (isFocused) drawCircle(colors.textPrimary, radius + 3.dp.toPx(), center, style = Stroke(2.dp.toPx()))
                drawCircle(colors.surface, radius + 2.dp.toPx(), center)
                drawCircle(colors.rain, radius, center)
            },
    )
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

/** From the upper edge to the middle of the line. */
private val LINE = 18.dp
private val THUMB = 9.dp
