package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.climate.CLIMATE_YEARS
import io.github.handsomevictor.weather.ui.components.withNameParts
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.weather.WeatherCard

/** How far the history of a place is, or why it has stopped. All states have the same height, as far as the texts allow. */
@Composable
internal fun DownloadCard(state: DownloadState, onCancel: () -> Unit, onLoad: () -> Unit, modifier: Modifier = Modifier) {
    WeatherCard(state.name.withNameParts(), modifier) {
        Column(Modifier.padding(horizontal = Dimens.cardPadding), Arrangement.spacedBy(8.dp)) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.text, Modifier.padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
                val label = stringResource(state.action.label)
                // There can be three of them. Whoever only hears the page has to know which one this is.
                val named = stringResource(R.string.climate_download_button, label, state.name)
                TextButton(
                    if (state.action == DownloadAction.Cancel) onCancel else onLoad,
                    Modifier.heightIn(min = Dimens.touchTarget).semantics { contentDescription = named },
                ) {
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
            Progress(state.done, state.isMoving)
            Note(stringResource(R.string.climate_download_once))
        }
    }
}

/** A year comes in one piece. Meanwhile the bar creeps on, so that the page does not look as if it hangs. */
@Composable
private fun Progress(done: Int, isMoving: Boolean) {
    val colors = AppTheme.colors
    val reduceMotion = LocalReduceMotion.current
    val part = done / CLIMATE_YEARS.toFloat()
    val moving = remember { Animatable(part) }
    val motion = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(done, isMoving, reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        moving.animateTo(part, motion)
        if (isMoving) moving.animateTo((done + 0.9f) / CLIMATE_YEARS, CREEPING)
    }
    Canvas(Modifier.fillMaxWidth().height(6.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f) }) {
        val corner = CornerRadius(size.height / 2)
        drawRoundRect(colors.divider, cornerRadius = corner)
        val width = (if (reduceMotion) part else moving.value).coerceIn(0f, 1f) * size.width
        if (width > 0) drawRoundRect(colors.rain, size = Size(maxOf(width, size.height), size.height), cornerRadius = corner)
    }
}

/** After 5 seconds, the longest that a year took in our tests, it has gone nine tenths of its way. */
private val CREEPING = spring<Float>(dampingRatio = 1f, stiffness = 0.6f)
