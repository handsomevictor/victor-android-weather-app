package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.ui.components.AppDialog
import io.github.handsomevictor.weather.ui.components.FittingName
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle
import java.time.LocalTime

/**
 * Which time the globe shows, what the colours mean, and where the data comes from.
 *
 * @param now the picture for this moment, or the nearest one that is there.
 * @param lack why there is no picture for the time on the globe.
 * @param onPlay starts the time, and stops it again.
 * @param onDownload loads the pictures of all days, so that nobody has to wait for them later.
 */
@Composable
internal fun GlobeCard(
    state: GlobeState,
    download: GlobeDownload?,
    layer: GlobeLayer,
    time: GlobeTime,
    now: Int,
    lack: Lack?,
    texts: GlobeTexts,
    units: Units,
    colors: GlobeColors,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onDownload: () -> Unit,
    onStop: () -> Unit,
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
            state.hasOnlyProblem -> Problem(stringResource(state.problem?.onEmptyGlobe ?: R.string.globe_update_none), texts.source, state.update, onRetry)
            else -> Shimmer(enabled = true) { TimeSkeleton() }
        }
        if (!state.hasOnlyProblem) {
            GlobeLegend(layer, colors, units, Modifier.padding(top = 4.dp))
            if (state.forecast != null) download?.let { DownloadRow(it, onDownload, onStop) }
            when (val forecast = state.forecast) {
                null -> SourceSkeleton(texts.source)
                else -> Source(
                    forecast.attribution, texts.source, texts.run(forecast), texts.hint(state, lack), state.update?.let { texts.update(it, texts.hint(state, lack)) },
                    state.update, onRetry, onRetry.takeIf { lack != Lack.Loading },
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
    val label = texts.time(pictures, step, layer)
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
    val days = remember(pictures, texts) { dayMarks(pictures, texts) }
    GlobeSlider(
        time, (pictures.positionAt(state.now.epochSecond.toDouble()) / pictures.frames.lastIndex.coerceAtLeast(1)).toFloat(), days,
        stringResource(R.string.globe_time), label,
    )
}

/** Where a new day begins on the phone. */
private fun dayMarks(pictures: GlobePictures, texts: GlobeTexts): List<DayMark> {
    val first = pictures.frames.first().valid.atZone(texts.phone).toLocalDate()
    val last = pictures.frames.last().valid
    return generateSequence(first.plusDays(1)) { it.plusDays(1) }
        .map { it.atTime(LocalTime.MIDNIGHT).atZone(texts.phone).toInstant() }.takeWhile { it < last }
        .map { DayMark(texts.day(it), (pictures.positionAt(it.epochSecond.toDouble()) / pictures.frames.lastIndex).toFloat()) }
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
private fun Problem(text: String, source: String, update: GlobeUpdate?, onRetry: () -> Unit) {
    WithRetry(onRetry, update = update) {
        Column(
            Modifier.verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WholeWords(text, style = MaterialTheme.typography.bodySmall)
            WholeWords(source, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * A sentence about a problem, and the button beside it or below it.
 *
 * @param update not null when the user decides about the updates. Then the button says that.
 */
@Composable
internal fun WithRetry(onRetry: () -> Unit, modifier: Modifier = Modifier, update: GlobeUpdate? = null, text: @Composable () -> Unit) {
    Layout(
        content = {
            text()
            val isPossible = update != GlobeUpdate.Running
            TextButton(onRetry, enabled = isPossible) {
                Text(
                    stringResource(if (update == null) R.string.problem_retry else R.string.globe_update),
                    color = if (isPossible) AppTheme.colors.rain else AppTheme.colors.textSecondary,
                )
            }
        },
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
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
 * What is wrong with the pictures, and where they come from. A tap explains more. From there, one more tap shows the complete text that ECMWF
 * asks for: it is long, and few people want to read it.
 *
 * @param updateText what stands beside the button, when the user decides about the updates.
 * @param onRetry null when the [hint] is no problem.
 */
@Composable
private fun Source(
    attribution: String, source: String, run: String, hint: String?, updateText: String?, update: GlobeUpdate?, onUpdate: () -> Unit, onRetry: (() -> Unit)?,
) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val style = MaterialTheme.typography.labelMedium
    // Not beside the source: with large letters there would be no room for its words.
    when {
        updateText != null -> WithRetry(onUpdate, update = update) { WholeWords(updateText, style = style) }
        hint != null && onRetry != null -> WithRetry(onRetry) { WholeWords(hint, style = style) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.touchTarget).clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.globe_about_data), role = Role.Button) { isOpen = true },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            if (updateText == null && hint != null && onRetry == null) WholeWords(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = style)
            WholeWords(source, color = AppTheme.colors.textSecondary, style = style)
            FittingName(run, style.copy(color = AppTheme.colors.textSecondary))
        }
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, Modifier.size(INFO), AppTheme.colors.textSecondary)
    }
    var showsWords by rememberSaveable { mutableStateOf(false) }
    if (isOpen) TextDialog(stringResource(R.string.globe_about_data), { isOpen = false }) { AboutData(onWords = { showsWords = true }) }
    if (showsWords) TextDialog(stringResource(R.string.globe_about_words), { showsWords = false }) { Paragraph(attribution.withBreaksInLongNames()) }
}

/** Something to read, and a button to close it. */
@Composable
private fun TextDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = AppDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.globe_close), color = AppTheme.colors.rain) } },
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling()), Arrangement.spacedBy(14.dp), content = content) },
)

@Composable
private fun Paragraph(text: String) =
    WholeWords(text, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium, isParagraph = true)

/** How the pictures get here, and what happens when that does not work. */
@Composable
private fun AboutData(onWords: () -> Unit) {
    for ((title, text) in listOf(
        R.string.globe_about_from to R.string.globe_about_from_text,
        R.string.globe_about_way to R.string.globe_about_way_text,
        R.string.globe_about_past to R.string.globe_about_past_text,
        R.string.globe_about_detail to R.string.globe_about_detail_text,
        R.string.globe_about_problem to R.string.globe_about_problem_text,
    )) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            WholeWords(stringResource(title), Modifier.semantics { heading() }, AppTheme.colors.textPrimary, style = MaterialTheme.typography.sectionTitle)
            Paragraph(stringResource(text))
        }
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = Dimens.touchTarget).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onWords),
        contentAlignment = Alignment.CenterStart,
    ) {
        WholeWords(
            stringResource(R.string.globe_about_words), color = AppTheme.colors.rain,
            style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
        )
    }
}

@Composable
private fun SourceSkeleton(source: String) {
    val style = MaterialTheme.typography.labelMedium
    // As high as the real one, also when the text needs two lines.
    Box(Modifier.heightIn(min = Dimens.touchTarget), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp, end = 8.dp + INFO)) {
            WholeWords(source, color = AppTheme.colors.textSecondary, style = style)
            // When nobody answers, this can take half a minute. Without a word that looks as if it hangs.
            Text(stringResource(R.string.globe_loading), color = AppTheme.colors.textSecondary, style = style)
        }
    }
}

/** The sign that a tap says more. */
private val INFO = 18.dp
