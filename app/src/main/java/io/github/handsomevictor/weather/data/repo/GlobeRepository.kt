package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.OnlyOnce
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
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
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
    /** Adds the times that are not in the list of a source. */
    private val complete: suspend (GlobeForecast) -> GlobeForecast = { it },
) {
    private val oneAtATime = Mutex()

    /** Until when a source that had a problem comes last. Otherwise every picture would wait for it again. */
    private val resting = ConcurrentHashMap<GlobeSource, Instant>()

    /** Null when there is none on the phone. */
    val forecast: Flow<GlobeForecast?> =
        manifests.observe().map { row -> row?.let { forecastIn(it) } }.distinctUntilChanged().flowOn(computation)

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
                    val frame = first(complete(new.forecast))
                    files.find(frame.file) ?: files.save(frame.file, source.picture(frame))
                }
            }
            val json = found?.json ?: saved?.json ?: return@refreshing RefreshResult.StillFresh
            manifests.put(GlobeManifestRow(fetchedAt = clock.instant().epochSecond, json = json))
            if (found == null) return@refreshing RefreshResult.StillFresh
            deleteOutdated(complete(found.forecast))
            RefreshResult.Updated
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
                // One source with a problem is no reason not to ask the next one.
                val json = answering { source.older(known.run, missing, first) }.getOrNull() ?: continue
                manifests.put(GlobeManifestRow(fetchedAt = clock.instant().epochSecond, json = json))
                isDone = true
                break
            }
            RefreshResult.Updated
        }
        isDone
    }

    /** The list of another forecast than [run], when this source has it and a picture of the same time as the [missing] one. */
    private suspend fun GlobeSource.older(run: Instant, missing: GlobeFrame, first: (GlobeForecast) -> GlobeFrame): String? {
        val found = newest(known = null, clock.instant())?.takeIf { it.forecast.run != run } ?: return null
        val frame = first(complete(found.forecast))
        if (frame.valid != missing.valid || frame.file == missing.file) return null
        files.find(frame.file) ?: files.save(frame.file, picture(frame))
        return found.json
    }

    /** Most pictures of the forecast before are not needed any more. What is over now stays, because it does not change. */
    private suspend fun deleteOutdated(forecast: GlobeForecast) {
        val frames = forecast.layers.values.flatMap { it.frames }
        val sources = sources()
        files.keepOnly(frames.flatMapTo(HashSet()) { frame -> sources.flatMap { it.detailed(frame) }.map { it.file } + frame.file })
    }

    private fun isNewest(forecast: GlobeForecast, row: GlobeManifestRow): Boolean {
        val now = clock.instant()
        // A forecast of the future means that the clock was changed.
        if (forecast.run > now) return false
        return !EcmwfGlobe.canHaveNewer(forecast.run, now) || isNewer(Instant.ofEpochSecond(row.fetchedAt), now, PATIENCE)
    }

    /** The names of the pictures that are on the phone, now and after every change. */
    val saved: Flow<Set<String>> = files.all

    private val onlyOnce = OnlyOnce()

    /** From the phone, or from a source. Throws an IOException when there is no answer. Never loads the same picture twice at the same time. */
    suspend fun load(frame: GlobeFrame): File =
        onlyOnce.run(frame.file) { files.find(frame.file) ?: files.save(frame.file, ask { it.picture(frame) }!!) }

    /**
     * The same picture with more detail, for a globe that is zoomed in. Null when there is none now: the one that is on the screen is still
     * there, so that is no problem that anybody has to know about.
     *
     * @param mayLoad false to take only what is on the phone.
     */
    suspend fun loadDetailed(frame: GlobeFrame, mayLoad: Boolean): File? {
        for (source in sources().restingLast()) {
            var asks = mayLoad
            for (detailed in source.detailed(frame)) {
                files.find(detailed.file)?.let { return it }
                if (!asks) continue
                try {
                    return files.save(detailed.file, source.picture(detailed))
                } catch (e: IOException) {
                    if (e is NoNetworkException) return null
                    // What is missing here can come from the forecast before. Any other problem is the same for both.
                    asks = e.isNotFound()
                } catch (_: IllegalArgumentException) {
                    asks = false
                }
            }
        }
        return null
    }

    /** The first answer. "Nothing newer" only counts when the source has all forecasts: otherwise another one could know more. */
    private suspend fun <T> ask(question: suspend (GlobeSource) -> T?): T? {
        val problems = mutableListOf<Exception>()
        val all = sources()
        for (source in all.restingLast()) {
            answering { question(source) }.onSuccess { answer ->
                resting -= source
                if (answer != null || source.knowsNewest || source === all.first()) return answer
            }.onFailure { problem ->
                problems += problem as Exception
                // That a picture is not there does not take long.
                if (!problem.isNotFound()) resting[source] = clock.instant() + REST
            }
        }
        // "Not found" would mean that nobody has it. But a source with a problem can have it later.
        throw problems.firstOrNull { !it.isNotFound() } ?: problems.first()
    }

    /** The best source first, but one that had a problem a moment ago comes last. */
    private fun List<GlobeSource>.restingLast() = sortedBy { source -> resting[source]?.let { clock.instant() < it } ?: false }

    /** A failure is a problem of this source, so the next one can be asked. Without a network, nobody else has to be asked. */
    private suspend fun <T> answering(question: suspend () -> T): Result<T> = try {
        Result.success(question())
    } catch (e: IOException) {
        if (e is NoNetworkException) throw e
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: DateTimeException) {
        Result.failure(e)
    }

    private fun Throwable.isNotFound() = this is HttpStatusException && status == NOT_FOUND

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
    private suspend fun forecastIn(row: GlobeManifestRow): GlobeForecast? = try {
        complete(parseGlobeManifest(json, row.json))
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
