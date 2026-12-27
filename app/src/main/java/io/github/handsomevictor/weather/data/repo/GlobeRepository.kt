package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.GlobeManifestDao
import io.github.handsomevictor.weather.data.local.GlobeManifestRow
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant

/** The pictures of the whole Earth: which ones there are, and the files. Old ones stay until there are new ones. */
class GlobeRepository(
    private val manifests: GlobeManifestDao,
    private val http: LimitedHttp,
    /** Ends with a slash. A debug build can change it, so it is asked for every time. */
    private val address: suspend () -> HttpUrl,
    private val files: GlobePictureFiles,
    private val json: Json,
    private val clock: Clock,
    private val computation: CoroutineDispatcher,
) {
    private val oneAtATime = Mutex()

    /** Null when there is none on the phone. */
    val forecast: Flow<GlobeForecast?> =
        manifests.observe().map { row -> row?.let(::forecastIn) }.distinctUntilChanged().flowOn(computation)

    /**
     * Looks for a new forecast, unless the saved one is newer than [maxAge].
     *
     * @param first the picture that will be on the screen. It is loaded before the new forecast takes the place of the old one, so that
     * the globe does not lose its colours in between.
     */
    suspend fun refresh(maxAge: Duration = LIFETIME, first: (GlobeForecast) -> GlobeFrame): RefreshResult = oneAtATime.withLock {
        refreshing {
            val saved = manifests.get()
            val isFresh = saved != null && isNewer(Instant.ofEpochSecond(saved.fetchedAt), clock.instant(), maxAge)
            if (isFresh && withContext(computation) { forecastIn(saved) } != null) return@refreshing RefreshResult.StillFresh
            val response = http.get(address().newBuilder().addPathSegment(MANIFEST).build())
            val forecast = withContext(computation) { parseGlobeManifest(json, response.text) }
            load(first(forecast))
            manifests.put(GlobeManifestRow(fetchedAt = clock.instant().epochSecond, json = response.text))
            RefreshResult.Updated
        }
    }

    /** The names of the pictures that are on the phone. */
    suspend fun saved(): Set<String> = files.names()

    /** From the phone, or from the source. Throws an IOException when there is no answer. */
    suspend fun load(frame: GlobeFrame): File =
        files.find(frame.file) ?: files.save(frame.file, http.bytes(address().newBuilder().addPathSegment(frame.file).build()))

    /** A file that turned out to be no picture. */
    suspend fun discard(frame: GlobeFrame) = files.delete(frame.file)

    /** The pictures belong to an address. With another one, everything starts again. */
    suspend fun deleteAll() {
        manifests.delete()
        files.deleteAll()
    }

    /** What an older version of the app has saved can have another format. */
    private fun forecastIn(row: GlobeManifestRow): GlobeForecast? = try {
        parseGlobeManifest(json, row.json)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: DateTimeException) {
        null
    }

    companion object {
        /** There is a new forecast every six hours. */
        val LIFETIME: Duration = Duration.ofHours(6)
        private const val MANIFEST = "manifest.json"
    }
}
