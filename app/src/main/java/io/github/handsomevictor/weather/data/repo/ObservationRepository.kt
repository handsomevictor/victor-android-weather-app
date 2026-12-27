package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.ObservationDao
import io.github.handsomevictor.weather.data.local.StationRow
import io.github.handsomevictor.weather.data.local.toRow
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.TextResponse
import io.github.handsomevictor.weather.data.remote.meteofrance.observationUrl
import io.github.handsomevictor.weather.data.remote.meteofrance.parseObservation
import io.github.handsomevictor.weather.data.remote.meteofrance.parseStations
import io.github.handsomevictor.weather.data.remote.meteofrance.stationListUrl
import io.github.handsomevictor.weather.domain.MAX_STATION_DISTANCE_KM
import io.github.handsomevictor.weather.domain.StationObservation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.math.cos

/** The optional key of the user. Null means that there is none. */
fun interface MeteoFranceKey {
    suspend fun get(): String?
}

/** Measurements of real weather stations, only in France and only with a key. */
class ObservationRepository(
    private val dao: ObservationDao,
    private val http: LimitedHttp,
    private val baseUrl: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    private val access: MeteoFranceAccess,
    private val key: MeteoFranceKey,
) {
    fun observation(point: GridPoint): Flow<StationObservation?> = dao.observe(point.id).map { it?.toObservation() }

    suspend fun refresh(point: GridPoint, maxAge: Duration = CacheLifetime.Observation.duration): RefreshResult = refreshing {
        // A key that was refused is not tried again until the user changes it.
        val key = key.get()?.takeIf { access.mayAsk(MeteoFranceApi.Observations) } ?: return@refreshing RefreshResult.StillFresh
        val saved = dao.get(point.id)
        if (saved != null && isNewer(Instant.ofEpochSecond(saved.fetchedAt), clock.instant(), maxAge)) {
            return@refreshing RefreshResult.StillFresh
        }
        updateStations { get(stationListUrl(baseUrl), key).text }

        // The station that worked last time first. The list does not say what a station measures.
        val nearest = nearestStations(point).sortedByDescending { (station, _) -> station.id == saved?.stationId }
        for ((station, distance) in nearest) {
            val response = get(observationUrl(baseUrl, station.id), key)
            val observation = parseObservation(json, response.text, station.toStation(), distance)
            if (observation?.temperature != null) {
                dao.put(observation.toRow(point, response.fetchedAt))
                return@refreshing RefreshResult.Updated
            }
        }
        RefreshResult.StillFresh
    }

    private suspend fun get(url: HttpUrl, key: String): TextResponse = try {
        http.get(url, headersOf("apikey", key))
    } catch (e: HttpStatusException) {
        // The user may have saved another key while this one was asked for.
        if (this.key.get() == key) access.refused(MeteoFranceApi.Observations, e.status)
        throw e
    }

    private suspend fun updateStations(download: suspend () -> String) {
        val fetchedAt = dao.stationsFetchedAt()
        val now = clock.instant()
        if (fetchedAt != null && CacheLifetime.Stations.isFresh(Instant.ofEpochSecond(fetchedAt), now)) return
        val stations = parseStations(download())
        if (stations.isEmpty()) return
        dao.replaceStations(stations.map { StationRow(it.id, it.name, it.point.latitude, it.point.longitude, now.epochSecond) })
    }

    private suspend fun nearestStations(point: GridPoint): List<Pair<StationRow, Double>> {
        val latitudes = MAX_STATION_DISTANCE_KM / KM_PER_DEGREE
        val longitudes = latitudes / cos(Math.toRadians(point.latitude)).coerceAtLeast(0.1)
        return dao.stationsWithin(
            point.latitude - latitudes, point.latitude + latitudes, point.longitude - longitudes, point.longitude + longitudes,
        )
            .map { it to it.toStation().point.distanceKm(point) }
            .filter { (_, distance) -> distance <= MAX_STATION_DISTANCE_KM }
            .sortedBy { (_, distance) -> distance }
            .take(MAX_TRIES)
    }

    private companion object {
        const val KM_PER_DEGREE = 111.0
        const val MAX_TRIES = 4
    }
}
