package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.ForecastDao
import io.github.handsomevictor.weather.data.local.ForecastRow
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.remote.openmeteo.forecastUrl
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.domain.Forecast
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Forecasts. The screen and the widgets read [forecast] and never wait for the network. [refresh]
 * writes to the database, and the flow then emits the new data.
 */
class ForecastRepository(
    private val dao: ForecastDao,
    private val http: LimitedHttp,
    private val baseUrl: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    private val parsing: CoroutineDispatcher,
) {
    /** Null as long as nothing was ever loaded for this place. */
    fun forecast(point: GridPoint): Flow<Forecast?> = dao.observe(point.id)
        .distinctUntilChanged()
        .map { rows -> rows.sortedByDescending { it.fetchedAt }.map(::parse).reduceOrNull(::fillGaps) }
        .flowOn(parsing)

    /**
     * Asks the source when the saved data is older than [maxAge].
     *
     * @param mayRetry false to ask only once, when the network seems to be bad.
     */
    suspend fun refresh(
        point: GridPoint,
        detail: ForecastDetail,
        maxAge: Duration = CacheLifetime.Forecast.duration,
        mayRetry: Boolean = true,
    ): RefreshResult = refreshing {
        if (isNew(point, detail, maxAge)) return@refreshing RefreshResult.StillFresh
        val url = forecastUrl(baseUrl, point, detail)
        val response = if (mayRetry) http.get(url) else http.get(url, retries = 0)
        // The same address within a minute gives the earlier answer again.
        if (response.fetchedAt.epochSecond == dao.fetchedAt(point.id, detail.name)) return@refreshing RefreshResult.StillFresh
        // Read it before saving it, so that a broken answer never replaces good data.
        val forecast = withContext(parsing) { parseForecast(json, response.text, response.fetchedAt) }
        if (forecast.hours.isEmpty()) return@refreshing RefreshResult.Failed(FailureReason.UnreadableAnswer)
        dao.put(
            ForecastRow(
                gridId = point.id,
                detail = detail.name,
                fetchedAt = response.fetchedAt.epochSecond,
                timezone = forecast.zone.id,
                temperature = forecast.current?.temperature,
                weatherCode = forecast.current?.weatherCode,
                json = response.text,
            ),
        )
        dao.deleteUnused(before = (clock.instant() - UNUSED_FOR).epochSecond)
        RefreshResult.Updated
    }

    /** The full forecast is not older than an hour. */
    suspend fun isFresh(point: GridPoint): Boolean = isNew(point, ForecastDetail.Full, CacheLifetime.Forecast.duration)

    /** The time zone of a place, from its newest forecast. Null when there is none. */
    suspend fun timezone(point: GridPoint): String? = dao.timezone(point.id)

    private suspend fun isNew(point: GridPoint, detail: ForecastDetail, maxAge: Duration): Boolean {
        // The full answer contains everything that a widget needs.
        val usable = if (detail == ForecastDetail.Widget) ForecastDetail.entries else listOf(detail)
        val newest = usable.mapNotNull { dao.fetchedAt(point.id, it.name) }.maxOrNull() ?: return false
        return isNewer(Instant.ofEpochSecond(newest), clock.instant(), maxAge)
    }

    private fun parse(row: ForecastRow) = parseForecast(json, row.json, Instant.ofEpochSecond(row.fetchedAt))

    private companion object {
        val UNUSED_FOR: Duration = Duration.ofDays(1)
    }

    /** The newest answer wins. The older one adds the hours, days and values that the newer one lacks. */
    private fun fillGaps(newer: Forecast, older: Forecast): Forecast {
        val hours = newer.hours.associateBy { it.time }
        val days = newer.days.associateBy { it.date }
        return newer.copy(
            current = newer.current?.let { new ->
                val old = older.current ?: return@let new
                new.copy(
                    apparentTemperature = new.apparentTemperature ?: old.apparentTemperature,
                    windSpeed = new.windSpeed ?: old.windSpeed,
                    windDirection = new.windDirection ?: old.windDirection,
                    windGusts = new.windGusts ?: old.windGusts,
                    humidity = new.humidity ?: old.humidity,
                    precipitation = new.precipitation ?: old.precipitation,
                    pressure = new.pressure ?: old.pressure,
                )
            } ?: older.current,
            hours = newer.hours.withGapsFrom(older.hours, { it.time }) { new, old ->
                new.copy(
                    temperature = new.temperature ?: old.temperature,
                    precipitationProbability = new.precipitationProbability ?: old.precipitationProbability,
                    precipitation = new.precipitation ?: old.precipitation,
                    weatherCode = new.weatherCode ?: old.weatherCode,
                    visibility = new.visibility ?: old.visibility,
                )
            },
            quarterHours = newer.quarterHours.ifEmpty { older.quarterHours },
            days = newer.days.withGapsFrom(older.days, { it.date }) { new, old ->
                new.copy(
                    weatherCode = new.weatherCode ?: old.weatherCode,
                    maxTemperature = new.maxTemperature ?: old.maxTemperature,
                    minTemperature = new.minTemperature ?: old.minTemperature,
                    precipitationProbability = new.precipitationProbability ?: old.precipitationProbability,
                    precipitation = new.precipitation ?: old.precipitation,
                    sunrise = new.sunrise ?: old.sunrise,
                    sunset = new.sunset ?: old.sunset,
                    sunIsUpAllDay = new.sunIsUpAllDay ?: old.sunIsUpAllDay,
                    uvIndex = new.uvIndex ?: old.uvIndex,
                )
            },
        )
    }

    /** Everything that is in one of the two lists. [fill] makes one out of two for the same time. */
    private fun <T, K : Comparable<K>> List<T>.withGapsFrom(older: List<T>, time: (T) -> K, fill: (T, T) -> T): List<T> {
        val old = older.associateBy(time)
        val known = mapTo(HashSet(), time)
        return (map { new -> old[time(new)]?.let { fill(new, it) } ?: new } + older.filter { time(it) !in known }).sortedBy(time)
    }
}
