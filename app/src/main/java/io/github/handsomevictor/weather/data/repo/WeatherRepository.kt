package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.chooseCurrentWeather
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration

/** @param result null when the phone could not be found and there was nothing to refresh. */
data class CurrentLocationRefresh(val place: Place?, val result: RefreshResult?)

data class PlaceWeather(val forecast: Forecast, val current: CurrentWeather?)

/** Forecast and measurements of one place together. The entry point for the screen and the widgets. */
class WeatherRepository(
    private val forecasts: ForecastRepository,
    private val observations: ObservationRepository,
    private val places: PlaceRepository,
    private val clock: Clock,
) {
    fun weather(point: GridPoint): Flow<PlaceWeather?> =
        combine(forecasts.forecast(point), observations.observation(point), clock.minutes()) { forecast, observation, now ->
            forecast?.let { PlaceWeather(it, chooseCurrentWeather(it.current, observation, now)) }
        }.distinctUntilChanged()

    /** Finds the phone and refreshes the weather there, unless it is newer than [maxAge]. */
    suspend fun refreshCurrentLocation(
        detail: ForecastDetail,
        background: Boolean,
        maxAge: Duration = CacheLifetime.Forecast.duration,
    ): CurrentLocationRefresh {
        var result: RefreshResult? = null
        val place = places.updateCurrentLocation(background) { point ->
            result = refresh(point, detail, maxAge)
            forecasts.timezone(point)
        }
        return CurrentLocationRefresh(place, result)
    }

    /**
     * A saved place. It gets the time zone of its forecast, because the place search does not always know it.
     *
     * @param mayRetry see [ForecastRepository.refresh].
     */
    suspend fun refresh(
        place: Place,
        detail: ForecastDetail,
        maxAge: Duration = CacheLifetime.Forecast.duration,
        mayRetry: Boolean = true,
    ): RefreshResult {
        val result = refresh(place.point, detail, maxAge, mayRetry)
        forecasts.timezone(place.point)?.let { places.setTimezone(place.id, it) }
        // The user can have deleted the place while its weather was on the way.
        places.forgetUnused(place.point)
        return result
    }

    /** True when the page of the app has nothing to ask for at this place. */
    suspend fun isFresh(point: GridPoint): Boolean = forecasts.isFresh(point)

    /**
     * The result is that of the forecast. Measurements come from another source at the same time, also when the forecast does not come.
     * They are an extra, the app works without them.
     */
    suspend fun refresh(
        point: GridPoint,
        detail: ForecastDetail,
        maxAge: Duration = CacheLifetime.Forecast.duration,
        mayRetry: Boolean = true,
    ): RefreshResult = coroutineScope {
        launch { observations.refresh(point, minOf(maxAge, CacheLifetime.Observation.duration)) }
        forecasts.refresh(point, detail, maxAge, mayRetry)
    }
}
