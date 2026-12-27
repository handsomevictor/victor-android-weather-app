package io.github.handsomevictor.weather.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.ui.alerts.AlertCards
import io.github.handsomevictor.weather.ui.alerts.label
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.work.AlertPolling
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class AlertDebugViewModel @Inject constructor(private val polling: AlertPolling) : ViewModel() {
    fun setLevel(level: AlertLevel?) {
        viewModelScope.launch { polling.setTest(level) }
    }
}

/**
 * Only in debug builds. The buttons walk one test alert through its whole life: new, raised, lowered, over. Below them is one card
 * of every level, as on the page of a place.
 */
@Composable
fun AlertDebugScreen(onBack: () -> Unit, onOpen: (String) -> Unit, model: AlertDebugViewModel = hiltViewModel()) {
    SettingsPage(stringResource(R.string.alert_debug_title), onBack) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (level in AlertLevel.entries) OutlinedButton({ model.setLevel(level) }) { Text(stringResource(level.label)) }
            OutlinedButton({ model.setLevel(null) }) { Text(stringResource(R.string.diagnostics_action_over)) }
        }
        val now = remember { Instant.now() }
        AlertCards(remember { samples(now) }, now, ZoneId.systemDefault(), onOpen)
    }
}

private fun samples(now: Instant): List<Alert> = listOf(
    AlertLevel.Red to Phenomenon.Thunderstorm, AlertLevel.Orange to Phenomenon.Wind, AlertLevel.Yellow to Phenomenon.SnowIce,
).mapIndexed { index, (level, phenomenon) ->
    val start = now + Duration.ofHours(20L * index)
    Alert(
        key = AlertKey("debug", "debug", phenomenon), level = level, areaName = "", start = start, end = start + Duration.ofHours(9),
        sourceTime = now, issuerName = "", isBestEffort = index == 1,
    )
}
