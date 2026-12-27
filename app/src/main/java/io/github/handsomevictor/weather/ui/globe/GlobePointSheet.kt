package io.github.handsomevictor.weather.ui.globe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.ui.components.FittingTitle
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.components.TextWithDots
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.filledButtonColors
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.weather.WeatherPage

/**
 * The weather now at the place that the user has tapped.
 *
 * @param onMap the value from the globe. It is known before the weather is loaded, and also without a connection.
 */
@Composable
internal fun GlobePointSheet(
    state: GlobePointState, coordinates: String, onMap: SpokenText?, onRetry: () -> Unit, onAdd: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling())
            .padding(start = Dimens.pagePadding, end = Dimens.pagePadding, bottom = Dimens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FittingTitle(
                    state.name.text(), MaterialTheme.typography.titleLarge.copy(color = AppTheme.colors.textPrimary), smallest = 14.sp,
                    modifier = Modifier.semantics { heading() },
                )
                TextWithDots(
                    listOfNotNull((state.name as? PointName.Known)?.country, coordinates).joinToString(" · "),
                    color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.labelMedium,
                )
            }
            IconButton(onClose, Modifier.size(Dimens.touchTarget)) {
                val description = stringResource(R.string.globe_close)
                Icon(painterResource(R.drawable.ic_close), description, Modifier.size(20.dp), AppTheme.colors.textSecondary)
            }
        }
        val isLoading = state.weather == null && state.problem == null
        Shimmer(isLoading) {
            when {
                state.weather != null -> Weather(state.weather)
                state.problem != null -> Problem(state.problem, onRetry)
                else -> WeatherSkeleton()
            }
        }
        if (onMap != null) {
            WholeWords(
                onMap.text, Modifier.semantics { contentDescription = onMap.spoken }, AppTheme.colors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // TalkBack says when it has worked.
        state.saving?.let { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { AddButton(it, onAdd) } }
    }
}

@Composable
private fun PointName.text(): String = when (this) {
    is PointName.Known -> name
    PointName.CurrentLocation -> stringResource(R.string.place_current)
    PointName.Searching, PointName.Unknown -> stringResource(R.string.globe_point)
}

@Composable
private fun Weather(page: WeatherPage) {
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(page.temperature, style = MaterialTheme.typography.displayMedium)
        Column(Modifier.weight(1f).heightIn(min = LINES), Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            page.summary?.let { WholeWords(it, style = MaterialTheme.typography.bodyMedium) }
            page.comparison?.let { WholeWords(it, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun WeatherSkeleton() {
    val loading = stringResource(R.string.globe_point_loading)
    Row(
        Modifier.clearAndSetSemantics { contentDescription = loading },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // The line of the number is as high as the number will be.
        Text("", style = MaterialTheme.typography.displayMedium)
        SkeletonBlock(72.dp, MaterialTheme.typography.displayMedium.height() * 0.8f)
        Column(Modifier.heightIn(min = LINES), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
            SkeletonBlock(180.dp, MaterialTheme.typography.bodyMedium.height())
            SkeletonBlock(140.dp, MaterialTheme.typography.bodySmall.height())
        }
    }
}

@Composable
private fun TextStyle.height(): Dp = with(LocalDensity.current) { fontSize.toDp() }

@Composable
private fun Problem(reason: FailureReason, onRetry: () -> Unit) {
    Row(
        Modifier.heightIn(min = LINES).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WholeWords(stringResource(reason.onPoint), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onRetry) { Text(stringResource(R.string.problem_retry), color = AppTheme.colors.rain) }
    }
}

private val FailureReason.onPoint: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.problem_no_connection
        FailureReason.Unreachable -> R.string.problem_unreachable
        FailureReason.SourceError -> R.string.problem_source_error
        FailureReason.Paused -> R.string.problem_paused
        FailureReason.UnreadableAnswer -> R.string.problem_unreadable
    }

@Composable
private fun AddButton(saving: Saving, onAdd: () -> Unit) {
    when (saving) {
        Saving.Possible, Saving.Running -> Button(onAdd, enabled = saving == Saving.Possible, colors = filledButtonColors()) {
            Text(stringResource(R.string.globe_point_add), fontWeight = FontWeight.SemiBold)
        }
        Saving.Saved -> Row(
            Modifier.heightIn(min = Dimens.touchTarget), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp), AppTheme.colors.rain)
            Text(stringResource(R.string.globe_point_added), style = MaterialTheme.typography.bodyMedium)
        }
        Saving.TooMany -> WholeWords(
            stringResource(R.string.places_too_many, PlaceRepository.MOST_PLACES), color = AppTheme.colors.textSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The room for the two lines next to the number. */
private val LINES = 52.dp
