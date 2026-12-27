package io.github.handsomevictor.weather.debug

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.local.ForecastRow
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.CacheLifetime
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

data class CacheState(@param:StringRes val name: Int, val savedAt: Instant?, val fresh: Boolean)
data class DebugState(val place: Place?, val caches: List<CacheState>, val raw: List<String>)

@HiltViewModel
class DebugViewModel @Inject constructor(
    places: PlaceRepository,
    private val weather: WeatherRepository,
    private val database: WeatherDatabase,
    private val clock: Clock,
    private val refresher: WidgetRefresher,
) : ViewModel() {
    private val pretty = Json { prettyPrint = true }

    val busy = MutableStateFlow(false)
    val lastResult = MutableStateFlow<RefreshResult?>(null)
    val notLocated = MutableStateFlow(false)

    val state = places.all.map { it.firstOrNull(Place::isCurrentLocation) }.flatMapLatest { place ->
        combine(
            place?.let { database.forecasts().observe(it.point.id) } ?: flowOf(emptyList()),
            place?.let { database.observations().observe(it.point.id) } ?: flowOf(null),
            clock.minutes(),
        ) { rows, observation, now ->
            fun cache(name: Int, savedAt: Long?, lifetime: CacheLifetime) = CacheState(
                name, savedAt?.let(Instant::ofEpochSecond), savedAt != null && lifetime.isFresh(Instant.ofEpochSecond(savedAt), now),
            )
            DebugState(
                place = place,
                caches = listOf(
                    cache(R.string.debug_cache_forecast, rows.savedAt(ForecastDetail.Full), CacheLifetime.Forecast),
                    cache(R.string.debug_cache_forecast_widget, rows.savedAt(ForecastDetail.Widget), CacheLifetime.Forecast),
                    cache(R.string.debug_cache_observation, observation?.fetchedAt, CacheLifetime.Observation),
                    cache(R.string.debug_cache_stations, database.observations().stationsFetchedAt(), CacheLifetime.Stations),
                    cache(R.string.debug_cache_search, database.geocodes().newest(), CacheLifetime.Geocode),
                ),
                raw = rows.maxByOrNull { it.fetchedAt }
                    ?.let { pretty.encodeToString(JsonElement.serializer(), pretty.parseToJsonElement(it.json)) }
                    ?.lines().orEmpty(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun List<ForecastRow>.savedAt(detail: ForecastDetail) = firstOrNull { it.detail == detail.name }?.fetchedAt

    /** Makes the saved forecast look as old as wanted, to see how the widgets show it. */
    fun setAge(hours: Long) {
        viewModelScope.launch {
            database.forecasts().setFetchedAt((clock.instant() - Duration.ofHours(hours)).epochSecond)
            refresher.redraw()
        }
    }

    fun refresh() {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                val refresh = weather.refreshCurrentLocation(ForecastDetail.Full, background = false, maxAge = Duration.ZERO)
                notLocated.value = refresh.place == null
                lastResult.value = refresh.result
            } finally {
                busy.value = false
            }
        }
    }
}
