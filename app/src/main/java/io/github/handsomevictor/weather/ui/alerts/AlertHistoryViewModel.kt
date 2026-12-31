package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.repo.AlertDetection
import io.github.handsomevictor.weather.data.repo.AlertRepository
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** @param alerts each one once, the one with the newest news first. */
@Immutable
data class AlertHistory(val alerts: List<AlertDetection>, val now: Instant)

@HiltViewModel
class AlertHistoryViewModel @Inject constructor(alerts: AlertRepository, clock: Clock) : ViewModel() {
    val state = combine(alerts.diagnostics, clock.minutes()) { diagnostics, now -> AlertHistory(diagnostics.detections, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
