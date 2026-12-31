package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.GlobeManifestDao
import io.github.handsomevictor.weather.data.local.GlobeManifestRow
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.ecmwf.EcmwfGlobe
import io.github.handsomevictor.weather.data.remote.globe.GlobeSource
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
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** The pictures of the whole Earth: which ones there are, and the files. Old ones stay until there are new ones. */
class GlobeRepository(
    private val manifests: GlobeManifestDao,
    /** The best one first. The next one is asked when it has a problem. */
    private val sources: suspend () -> List<GlobeSource>,
    private val files: GlobePictureFiles,
    private val settings: GlobeSettings,
    private val json: Json,
    private val clock: Clock,
    private val computation: CoroutineDispatcher,
) {
    private val oneAtATime = Mutex()

    /** Until when a source that had a problem comes last. Otherwise every picture would wait for it again. */
    private val resting = ConcurrentHashMap<GlobeSource, Instant>()

    /** Null when there is none on the phone. */
    val forecast: Flow<GlobeForecast?> =
        manifests.observe().map { row -> row?.let(::forecastIn) }.distinctUntilChanged().flowOn(computation)

    /**
     * Looks for a new forecast, when there can be one.
     *
     * @param isUrgent ask also when the saved one should be the newest.
     * @param isPatient do not ask again a moment after nobody had an answer. The result is the same problem then.
     * @param first the picture that will be on the screen. It is loaded before the new forecast takes the place of the old one, so that
     * the globe does not lose its colours in between.
     */
    suspend fun refresh(isUrgent: Boolean = false, isPatient: Boolean = false, first: (GlobeForecast) -> GlobeFrame): RefreshResult = oneAtATime.withLock {
        if (isPatient) {
            // Saved, because it also counts when the app was closed in between.
            settings.lastProblem()?.takeIf { (time, _) -> isNewer(time, clock.instant(), AFTER_PROBLEM) }?.let { (_, reason) -> return RefreshResult.Failed(reason) }
        }
        val result = refreshing {
            val saved = manifests.get()
            val known = saved?.let { withContext(computation) { forecastIn(it) } }
            if (!isUrgent && known != null && isNewest(known, saved)) return@refreshing RefreshResult.StillFresh
            val found = ask { source ->
                source.newest(known?.run, clock.instant())?.also { new ->
                    val frame = first(new.forecast)
                    files.find(frame.file) ?: files.save(frame.file, source.picture(frame))
                }
            }
            val json = found?.json ?: saved?.json ?: return@refreshing RefreshResult.StillFresh
            manifests.put(GlobeManifestRow(fetchedAt = clock.instant().epochSecond, json = json))
            if (found == null) RefreshResult.StillFresh else RefreshResult.Updated
        }
        // Without a network nobody was asked.
        settings.setLastProblem((result as? RefreshResult.Failed)?.reason?.takeIf { it != FailureReason.NoConnection }?.let { clock.instant() to it })
        result
    }

    /**
     * The best source has told about its newest forecast and does not answer any more, and the others do not have that one yet. An older
     * forecast with colours is better than a newer one without. The next [refresh] looks for the newer one again.
     *
     * @param missing the picture that nobody has. It has to be the one on the screen, because all others change, too.
     * @param first the picture that will be on the screen.
     * @return whether there is another forecast now, with a picture of the same time.
     */
    suspend fun goBack(missing: GlobeFrame, first: (GlobeForecast) -> GlobeFrame): Boolean = oneAtATime.withLock {
        var isDone = false
        refreshing {
            val known = manifests.get()?.let { withContext(computation) { forecastIn(it) } }
            if (known == null || first(known) != missing) return@refreshing RefreshResult.StillFresh
            for (source in sources().drop(1)) {
                val found = source.newest(known = null, clock.instant())?.takeIf { it.forecast.run != known.run } ?: continue
                val frame = first(found.forecast)
                if (frame.valid != missing.valid) continue
                files.find(frame.file) ?: files.save(frame.file, source.picture(frame))
                manifests.put(GlobeManifestRow(fetchedAt = clock.instant().epochSecond, json = found.json))
                isDone = true
                break
            }
            RefreshResult.Updated
        }
        isDone
    }

    private fun isNewest(forecast: GlobeForecast, row: GlobeManifestRow): Boolean {
        val now = clock.instant()
        // A forecast of the future means that the clock was changed.
        if (forecast.run > now) return false
        return !EcmwfGlobe.canHaveNewer(forecast.run, now) || isNewer(Instant.ofEpochSecond(row.fetchedAt), now, PATIENCE)
    }

    /** The names of the pictures that are on the phone. */
    suspend fun saved(): Set<String> = files.names()

    /** From the phone, or from a source. Throws an IOException when there is no answer. */
    suspend fun load(frame: GlobeFrame): File = files.find(frame.file) ?: files.save(frame.file, ask { it.picture(frame) }!!)

    /**
     * The same picture with more detail, for a globe that is zoomed in. Null when there is none now: the one that is on the screen is still
     * there, so that is no problem that anybody has to know about.
     *
     * @param mayLoad false to take only what is on the phone.
     */
    suspend fun loadDetailed(frame: GlobeFrame, mayLoad: Boolean): File? {
        var asks = mayLoad
        for (source in sources()) {
            for (detailed in source.detailed(frame)) {
                files.find(detailed.file)?.let { return it }
                if (!asks) continue
                try {
                    return files.save(detailed.file, source.picture(detailed))
                } catch (e: IOException) {
                    // What is missing here can come from the forecast before. Any other problem is the same for both.
                    asks = e.isNotFound()
                } catch (_: IllegalArgumentException) {
                    asks = false
                }
            }
        }
        return null
    }

    /** The first answer. "Nothing newer" only counts when the best source says it: that one could know more. */
    private suspend fun <T> ask(question: suspend (GlobeSource) -> T?): T? {
        val problems = mutableListOf<Exception>()
        suspend fun GlobeSource.answer(): Result<T?>? = try {
            Result.success(question(this).also { resting -= this })
        } catch (e: IOException) {
            // Without a network, nobody else has to be asked.
            if (e is NoNetworkException) throw e
            problems += e
            null
        } catch (e: IllegalArgumentException) {
            problems += e
            null
        } catch (e: DateTimeException) {
            problems += e
            null
        }
        val all = sources()
        for (source in all.sortedBy { source -> resting[source]?.let { clock.instant() < it } ?: false }) {
            val before = problems.size
            val answer = source.answer()
            if (answer != null && (answer.getOrNull() != null || source === all.first())) return answer.getOrNull()
            // That a picture is not there does not take long.
            if (problems.size > before && !problems.last().isNotFound()) resting[source] = clock.instant() + REST
        }
        // "Not found" would mean that nobody has it. But a source with a problem can have it later.
        throw problems.firstOrNull { !it.isNotFound() } ?: problems.first()
    }

    private fun Exception.isNotFound() = this is HttpStatusException && status == NOT_FOUND

    /** A file that turned out to be no picture. */
    suspend fun discard(frame: GlobeFrame) = discard(frame.file)
    suspend fun discard(file: String) = files.delete(file)

    /** The pictures belong to an address. With another one, everything starts again. */
    suspend fun deleteAll() {
        settings.setLastProblem(null)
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

    private companion object {
        /** Between two questions, when a new forecast could be there but is late. */
        val PATIENCE: Duration = Duration.ofMinutes(10)
        val REST: Duration = Duration.ofMinutes(5)
        val AFTER_PROBLEM: Duration = Duration.ofMinutes(1)
        const val NOT_FOUND = 404
    }
}
