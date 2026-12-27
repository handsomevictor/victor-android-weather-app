package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.repo.AlertDetails
import io.github.handsomevictor.weather.data.repo.AlertRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** One alert for its page. @param details null when the app does not know it any more. */
@Immutable
data class AlertPageState(val details: AlertDetails?, val now: Instant)

/** Everything comes from the database, so it is there at once, also without a network. */
@HiltViewModel
class AlertViewModel @Inject constructor(private val alerts: AlertRepository, private val clock: Clock) : ViewModel() {
    private val pages = mutableMapOf<String, StateFlow<AlertPageState?>>()

    fun page(id: String): StateFlow<AlertPageState?> = pages.getOrPut(id) {
        combine(alerts.alert(id), clock.minutes(), ::AlertPageState).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }
}
