package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.data.repo.AlertChoices
import io.github.handsomevictor.weather.data.repo.AlertCoverage
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckInterval
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.work.AlertPolling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class AlertSettingsState(val choices: AlertChoices, val places: List<CoveredPlace>)

/** @param coverage null as long as it is not known. */
@Immutable
data class CoveredPlace(val place: Place, val coverage: AlertCoverage?)

@HiltViewModel
class AlertSettingsViewModel @Inject constructor(
    private val settings: AlertSettings,
    private val alerts: AlertRepository,
    private val polling: AlertPolling,
    places: PlaceRepository,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel(), AlertSettingsActions {
    val state = combine(settings.choices, places.all.distinctUntilChanged().flatMapLatest(::covered), ::AlertSettingsState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun covered(places: List<Place>): Flow<List<CoveredPlace>> =
        if (places.isEmpty()) flowOf(emptyList())
        else combine(places.map { place -> alerts.coverage(place).map { CoveredPlace(place, it) } }) { it.toList() }

    // AlertPolling follows the settings: it checks at once, and plans or stops the checks.
    override fun setOn(on: Boolean) = save { settings.setOn(on) }
    override fun setOn(place: Place, on: Boolean) = save { settings.setOn(place, on) }
    override fun setMinimumLevel(level: AlertLevel) = save { settings.setMinimumLevel(level) }
    override fun setInterval(interval: CheckInterval) = save { settings.setInterval(interval) }

    /** Notifications that were not allowed are shown now, and the fixed times can become exact. */
    fun onPhoneChanged() = save { polling.restore() }

    /** Goes on when the page is closed at once. */
    private fun save(block: suspend () -> Unit) {
        scope.launch { block() }
    }
}
