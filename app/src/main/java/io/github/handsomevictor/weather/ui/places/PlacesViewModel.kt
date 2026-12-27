package io.github.handsomevictor.weather.ui.places

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.local.RemovedPlace
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.hourAt
import io.github.handsomevictor.weather.domain.ifCurrent
import io.github.handsomevictor.weather.domain.key
import io.github.handsomevictor.weather.domain.sunIsUpAt
import io.github.handsomevictor.weather.domain.temperatureAt
import io.github.handsomevictor.weather.work.RefreshTrigger
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** One row in the list of places. */
@Immutable
data class PlaceItem(
    /** The [key] of the place. */
    val key: Long,
    val point: GridPoint,
    /** Empty when the name of the current location is not known. */
    val name: String,
    val region: String? = null,
    val country: String? = null,
    /** "6°". Null when nothing is known about the weather there. */
    val temperature: String? = null,
    val condition: WeatherCondition? = null,
    val isDay: Boolean = true,
)

@HiltViewModel
class PlacesViewModel @Inject constructor(
    private val places: PlaceRepository,
    private val weather: WeatherRepository,
    private val refresher: WidgetRefresher,
    private val open: OpenPlace,
    private val settings: Settings,
    private val clock: Clock,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    /** By grid point, so that the weather stays when only the order of the places changes. */
    private val weathers = HashMap<GridPoint, StateFlow<PlaceWeather?>>()

    /** The current location first. Null until the database has answered. */
    val items: StateFlow<List<PlaceItem>?> = places.all
        .flatMapLatest { all -> if (all.isEmpty()) flowOf(emptyList()) else combine(all.map(::item)) { it.asList() } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun item(place: Place): Flow<PlaceItem> {
        val weather = weathers.getOrPut(place.point) {
            weather.weather(place.point).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
        }
        return combine(weather, clock.minutes(), settings.units) { data, now, units -> placeItem(place, data, now, units) }
    }

    /** Opens the page of a place. */
    fun open(key: Long) = open.open(key)

    /** Saves a place and opens it. Its page is ready when this returns, so that the user sees no other one first. */
    suspend fun add(found: FoundPlace): AddResult {
        val result = scope.async { places.add(found) }.await()
        val id = when (result) {
            is AddResult.Added -> result.id
            is AddResult.AlreadyThere -> result.id
            AddResult.TooMany -> return result
        }
        open.open(id)
        val place = places.all.first { all -> all.any { it.key == id } }.first { it.key == id }
        scope.launch { refresher.refreshWhenOld(place) }
        open.awaitPage(id)
        return result
    }

    /** Null when the place is already gone. */
    suspend fun remove(key: Long): RemovedPlace? = scope.async { places.remove(key).also { refresher.redraw() } }.await()

    fun restore(removed: RemovedPlace) {
        scope.launch {
            places.restore(removed)
            refresher.redraw()
        }
    }

    /** @param to the position among the places that the user can move. */
    fun move(key: Long, to: Int) {
        scope.launch {
            places.move(key, to)
            // The widgets show the first place when the phone was never found.
            refresher.redraw()
        }
    }

    /** The user has just allowed the app to look for the phone. */
    fun findPhone() {
        open.open(HERE)
        scope.launch { refresher.refresh(null, RefreshTrigger.Pulled) }
    }
}

/** The same temperature and symbol as on the page of the place. */
internal fun placeItem(place: Place, weather: PlaceWeather?, now: Instant, units: Units): PlaceItem {
    val forecast = weather?.forecast
    val current = weather?.current?.conditions?.ifCurrent(now)
    return PlaceItem(
        key = place.key,
        point = place.point,
        name = place.name,
        region = place.region,
        country = place.country,
        temperature = forecast?.temperatureAt(now, current)?.let { formatTemperature(it, units.temperature) },
        condition = WeatherCondition.of(current?.weatherCode ?: forecast?.hourAt(now)?.weatherCode),
        isDay = current?.isDay ?: forecast?.sunIsUpAt(now) ?: true,
    )
}
