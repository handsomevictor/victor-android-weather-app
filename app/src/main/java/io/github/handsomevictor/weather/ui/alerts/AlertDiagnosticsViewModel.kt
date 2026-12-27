package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.work.AlertPolling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

@Immutable
data class DiagnosticsState(
    val diagnostics: AlertDiagnostics,
    /** Alerts are switched on for at least one place, so there have to be checks. */
    val isNeeded: Boolean,
    val hasPlace: Boolean,
    val now: Instant,
) {
    /** No check has reached a source for a long time. Not in the first moment, before the first one has ended. */
    val isLate: Boolean
        get() {
            val lastSuccess = diagnostics.lastSuccess
            return isNeeded && diagnostics.checks.isNotEmpty() && (lastSuccess == null || Duration.between(lastSuccess, now) > TOO_LONG)
        }

    private companion object {
        val TOO_LONG: Duration = Duration.ofHours(3)
    }
}

@HiltViewModel
class AlertDiagnosticsViewModel @Inject constructor(
    alerts: AlertRepository,
    places: PlaceRepository,
    private val polling: AlertPolling,
    clock: Clock,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    val state = combine(alerts.diagnostics, alerts.isNeeded, places.all.map { it.isNotEmpty() }, clock.minutes(), ::DiagnosticsState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Goes on when the user leaves the app at once to see the notification. */
    fun sendTest() {
        scope.launch { polling.sendTest() }
    }

    fun onPhoneChanged() {
        scope.launch { polling.restore() }
    }
}
