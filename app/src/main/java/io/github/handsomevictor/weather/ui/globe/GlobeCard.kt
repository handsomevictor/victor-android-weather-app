package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.ui.components.AppDialog
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.components.TextWithDots
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import java.time.LocalTime

/**
 * Which time the globe shows, what the colours mean, and where the data comes from.
 *
 * @param now the picture for this moment.
 * @param lack why there is no picture for the time on the globe.
 * @param onPlay starts the time, and stops it again.
 */
@Composable
internal fun GlobeCard(
    state: GlobeState,
    layer: GlobeLayer,
    time: GlobeTime,
    now: Int,
    lack: Lack?,
    texts: GlobeTexts,
    units: Units,
    colors: GlobeColors,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = Modifier.verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling())
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface)
            .then(if (state.hasOnlyProblem) Modifier else scroll).padding(horizontal = Dimens.cardPadding, vertical = 4.dp),
    ) {
        val pictures = state.forecast?.layers?.getValue(layer)
        when {
            pictures != null -> TimeControls(pictures, layer, time, now, texts, state, onPlay)
            state.problem != null -> Problem(state.problem, onRetry)
            else -> Shimmer(enabled = true) { TimeSkeleton() }
        }
        if (!state.hasOnlyProblem) {
            GlobeLegend(layer, colors, units, Modifier.padding(top = 4.dp))
            when (val forecast = state.forecast) {
                null -> SourceSkeleton()
                else -> Source(
                    forecast.attribution, texts.source(forecast, state.now), texts.hint(state, lack),
                    onRetry.takeIf { lack != Lack.Loading },
                )
            }
        }
    }
}

@Composable
private fun TimeControls(
    pictures: GlobePictures, layer: GlobeLayer, time: GlobeTime, now: Int, texts: GlobeTexts, state: GlobeState, onPlay: () -> Unit,
) {
    // It changes with every step, and only these few texts with it.
    val step = time.step.coerceIn(pictures.frames.indices)
    val label = texts.time(pictures, step, layer, state.now)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayButton(time.isPlaying, onPlay)
        Box(Modifier.weight(1f), Alignment.CenterStart) {
            // The room for the button is always there, on a small screen in a line of its own. So the card keeps its height.
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                val hidden = if (time.isNow) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier
                Text(label, hidden.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
                BackToNow(isVisible = !time.isNow) { time.goTo(now, isNow = true) }
            }
            if (time.isNow) Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
    val days = remember(pictures, texts, state.now) { dayMarks(pictures, texts, state) }
    GlobeSlider(
        time, now.toFloat() / pictures.frames.lastIndex.coerceAtLeast(1), days, stringResource(R.string.globe_time), label,
    )
}

/** Where a new day begins on the phone. */
private fun dayMarks(pictures: GlobePictures, texts: GlobeTexts, state: GlobeState): List<DayMark> {
    val first = pictures.frames.first().valid.atZone(texts.phone).toLocalDate()
    val last = pictures.frames.last().valid
    return generateSequence(first.plusDays(1)) { it.plusDays(1) }
        .map { it.atTime(LocalTime.MIDNIGHT).atZone(texts.phone).toInstant() }.takeWhile { it < last }
        .map { DayMark(texts.day(it, state.now), (pictures.positionAt(it.epochSecond.toDouble()) / pictures.frames.lastIndex).toFloat()) }
        .toList()
}

@Composable
private fun PlayButton(isPlaying: Boolean, onClick: () -> Unit) {
    val description = stringResource(if (isPlaying) R.string.globe_pause else R.string.globe_play)
    Box(
        Modifier.size(Dimens.touchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }.padding(4.dp).background(AppTheme.colors.rain, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play), contentDescription = null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

/** Its room is always there, so that nothing moves when it appears. */
@Composable
private fun BackToNow(isVisible: Boolean, onClick: () -> Unit) {
    val alpha by animateFloatAsState(if (isVisible) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec())
    TextButton(
        onClick, Modifier.graphicsLayer { this.alpha = alpha }.then(if (isVisible) Modifier else Modifier.clearAndSetSemantics {}),
        enabled = isVisible,
    ) {
        Text(stringResource(R.string.globe_back_to_now), color = AppTheme.colors.rain)
    }
}

/** Stands where the time would be. The globe with its coasts can still be used. In a low card only the text scrolls, not the button. */
@Composable
private fun Problem(reason: FailureReason, onRetry: () -> Unit) {
    Layout(
        content = {
            WholeWords(
                stringResource(reason.onEmptyGlobe),
                Modifier.verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling()).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onRetry) { Text(stringResource(R.string.problem_retry), color = AppTheme.colors.rain) }
        },
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) { (text, button), constraints ->
        val placedButton = button.measure(Constraints())
        val beside = constraints.maxWidth - placedButton.width - 8.dp.roundToPx()
        // With large letters, a narrow text is so high that the button takes less room below it.
        val isBelow = text.maxIntrinsicHeight(constraints.maxWidth) + placedButton.height < text.maxIntrinsicHeight(beside)
        val placedText = when {
            isBelow -> text.measure(constraints.copy(minHeight = 0).offset(vertical = -placedButton.height))
            else -> text.measure(constraints.copy(minWidth = 0, maxWidth = beside.coerceAtLeast(0), minHeight = 0))
        }
        val height = when {
            isBelow -> placedText.height + placedButton.height
            else -> maxOf(placedText.height, placedButton.height, Dimens.touchTarget.roundToPx())
        }
        layout(constraints.maxWidth, height) {
            placedText.place(0, if (isBelow) 0 else (height - placedText.height) / 2)
            placedButton.place(constraints.maxWidth - placedButton.width, if (isBelow) placedText.height else (height - placedButton.height) / 2)
        }
    }
}

@Composable
private fun TimeSkeleton() {
    Row(
        Modifier.height(Dimens.touchTarget),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SkeletonBlock(40.dp, 40.dp, Modifier.clip(CircleShape))
        SkeletonBlock(96.dp, 16.dp)
    }
    Box(Modifier.fillMaxWidth().height(Dimens.touchTarget).padding(top = 16.dp)) {
        Spacer(Modifier.fillMaxWidth().height(4.dp).background(AppTheme.colors.divider, CircleShape))
    }
}

/**
 * Where the pictures come from, and what is wrong with them. A tap shows the complete text that ECMWF asks for.
 *
 * @param onRetry null when the [hint] is no problem.
 */
@Composable
private fun Source(attribution: String, text: String, hint: String?, onRetry: (() -> Unit)?) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).heightIn(min = Dimens.touchTarget).clip(MaterialTheme.shapes.small)
                .clickable(onClickLabel = stringResource(R.string.globe_about_data), role = Role.Button) { isOpen = true },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                if (hint != null) {
                    WholeWords(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelMedium)
                }
                TextWithDots(text, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.labelMedium)
            }
            if (hint == null || onRetry == null) {
                Icon(painterResource(R.drawable.ic_info), contentDescription = null, Modifier.size(18.dp), AppTheme.colors.textSecondary)
            }
        }
        if (hint != null && onRetry != null) {
            TextButton(onRetry) { Text(stringResource(R.string.problem_retry), color = AppTheme.colors.rain) }
        }
    }
    if (isOpen) {
        AppDialog(
            onDismissRequest = { isOpen = false },
            confirmButton = { TextButton({ isOpen = false }) { Text(stringResource(R.string.globe_close), color = AppTheme.colors.rain) } },
            title = { Text(stringResource(R.string.globe_about_data)) },
            text = {
                Text(
                    attribution.withBreaksInLongNames(), Modifier.verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
    }
}

@Composable
private fun SourceSkeleton() {
    val textHeight = with(LocalDensity.current) { MaterialTheme.typography.labelMedium.fontSize.toDp() }
    Row(Modifier.height(Dimens.touchTarget), verticalAlignment = Alignment.CenterVertically) { SkeletonBlock(220.dp, textHeight) }
}
