package io.github.handsomevictor.weather.debug

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.ui.components.filledButtonColors
import io.github.handsomevictor.weather.ui.globe.GlobeDebugCard
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Only in debug builds: what is in the database, and how old it is. */
@Composable
fun DebugScreen(model: DebugViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val result by model.lastResult.collectAsStateWithLifecycle()
    val notLocated by model.notLocated.collectAsStateWithLifecycle()
    // Also refresh without the permission: the last known place may still be there.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = Dimens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { Text(stringResource(R.string.debug_title), style = MaterialTheme.typography.headlineSmall) }
        item {
            Button(
                onClick = { permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                enabled = !busy, colors = filledButtonColors(),
            ) {
                Text(stringResource(R.string.debug_locate))
            }
        }
        val status = when {
            busy -> R.string.debug_busy
            notLocated -> R.string.debug_not_located
            else -> null
        }
        (status?.let { item { Text(stringResource(it), color = AppTheme.colors.textSecondary) } })
            ?: result?.let { item { Text(it.text(), color = AppTheme.colors.textSecondary) } }
        item {
            Text(
                state?.place?.let { stringResource(R.string.debug_place, it.name.ifEmpty { stringResource(R.string.place_current) }, it.point.id) }
                    ?: stringResource(R.string.debug_no_place),
            )
        }
        item { Text(stringResource(R.string.debug_cache), style = MaterialTheme.typography.titleMedium) }
        items(state?.caches.orEmpty(), key = { it.name }) { Text(stringResource(R.string.debug_cache_line, stringResource(it.name), it.text()), style = MaterialTheme.typography.bodySmall) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (hours in listOf(0L, 4L, 13L)) OutlinedButton(onClick = { model.setAge(hours) }) { Text(stringResource(R.string.debug_age, hours)) }
            }
        }
        item { GlobeDebugCard() }
        item { Text(stringResource(R.string.debug_raw), style = MaterialTheme.typography.titleMedium) }
        items(state?.raw.orEmpty()) { Text(it, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun CacheState.text(): String = when {
    savedAt == null -> stringResource(R.string.debug_cache_empty)
    fresh -> stringResource(R.string.debug_cache_fresh, savedAt.local())
    else -> stringResource(R.string.debug_cache_expired, savedAt.local())
}

@Composable
private fun RefreshResult.text(): String = when (this) {
    RefreshResult.Updated -> stringResource(R.string.debug_result_updated)
    RefreshResult.StillFresh -> stringResource(R.string.debug_result_fresh)
    is RefreshResult.Failed -> stringResource(R.string.debug_result_failed, stringResource(reason.text))
}

@get:StringRes
private val FailureReason.text: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.failure_no_connection
        FailureReason.Unreachable -> R.string.failure_unreachable
        FailureReason.SourceError -> R.string.failure_source_error
        FailureReason.Paused -> R.string.failure_paused
        FailureReason.UnreadableAnswer -> R.string.failure_unreadable
    }

private fun Instant.local(): String = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(atZone(ZoneId.systemDefault()))
