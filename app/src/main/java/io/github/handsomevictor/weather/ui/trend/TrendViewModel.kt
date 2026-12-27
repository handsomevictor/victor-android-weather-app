package io.github.handsomevictor.weather.ui.trend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.repo.CacheLifetime
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.TrendRepository
import io.github.handsomevictor.weather.domain.Trend
import io.github.handsomevictor.weather.domain.WeekTrend
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock

sealed interface TrendState {
    data object Loading : TrendState
    data class Loaded(val weeks: List<WeekTrend>) : TrendState
    data class Failed(val reason: FailureReason) : TrendState

    /** The source has no trend for this place. */
    data object Nothing : TrendState
}

/** The trend of one place. */
@HiltViewModel(assistedFactory = TrendViewModel.Factory::class)
class TrendViewModel @AssistedInject constructor(
    @Assisted private val point: GridPoint,
    private val trends: TrendRepository,
    private val clock: Clock,
) : ViewModel() {
    @AssistedFactory
    interface Factory {
        fun create(point: GridPoint): TrendViewModel
    }

    private val failure = MutableStateFlow<FailureReason?>(null)
    private var running: Job? = null

    val state: StateFlow<TrendState> = combine(trends.trend(point), failure, ::stateOf)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrendState.Loading)

    /** Asks the source, but only when the saved trend is older than a day. */
    fun refresh() {
        if (running?.isActive == true) return
        failure.value = null
        running = viewModelScope.launch { failure.value = (trends.refresh(point) as? RefreshResult.Failed)?.reason }
    }

    private fun stateOf(trend: Trend?, failure: FailureReason?): TrendState {
        val now = clock.instant()
        val weeks = trend?.afterDailyForecast(now).orEmpty()
        return when {
            // Also when it is older than a day. It changes slowly.
            weeks.isNotEmpty() -> TrendState.Loaded(weeks)
            trend != null && CacheLifetime.Seasonal.isFresh(trend.fetchedAt, now) -> TrendState.Nothing
            failure != null -> TrendState.Failed(failure)
            else -> TrendState.Loading
        }
    }
}
