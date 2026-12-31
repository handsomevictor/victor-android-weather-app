package io.github.handsomevictor.weather.ui.globe

import android.graphics.ImageDecoder
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.refreshing
import io.github.handsomevictor.weather.domain.globe.GlobeDemand
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeProgress
import io.github.handsomevictor.weather.domain.globe.GlobeTask
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why the globe shows no weather for a time. */
internal enum class Lack {
    Loading, Offline, Failed, NotAsked,

    /** There is a picture, but not the one for this moment. */
    NotNow,
}

/** The pictures in the memory by the name of their file, and those that could not be loaded. */
internal data class LoadedPictures(
    val opened: Map<String, GlobePicture> = emptyMap(),
    /** The names of the files on the phone. Null until they are known. */
    val saved: Set<String>? = null,
    val failed: Map<String, FailureReason> = emptyMap(),
    val isBroken: Boolean = false,
    /** The one on the screen with more detail, for a globe that is zoomed in. */
    val detailed: DetailedPicture? = null,
    /** Grows when what has failed gets another chance. */
    val attempt: Int = 0,
    /** The phone has no connection at all, so nothing can come. */
    val isOffline: Boolean = false,
    /** False when nothing is loaded until the user asks for it. */
    val mayLoad: Boolean = true,
) {
    val progress get() = GlobeProgress(opened.keys, saved.orEmpty(), failed.keys, isBroken)

    /**
     * The picture for this moment. When that one cannot come, the nearest one that is on the phone: the page says of when it is.
     *
     * @param now which of the [frames] is the right one.
     */
    fun bestFor(now: Int, frames: List<GlobeFrame>): Int {
        val lack = lackOf(frames[now])
        if (lack == null || lack == Lack.Loading) return now
        return frames.indices.filter { frames[it].file in opened || frames[it].file in saved.orEmpty() }.minByOrNull { abs(it - now) } ?: now
    }

    /** Null when the picture is there. Without a connection nobody has to wait until an attempt has failed. */
    fun lackOf(frame: GlobeFrame): Lack? = when {
        frame.file in opened -> null
        !mayLoad && saved != null && frame.file !in saved -> Lack.NotAsked
        frame.file in failed -> if (isOffline) Lack.Offline else Lack.Failed
        isOffline && saved != null && frame.file !in saved -> Lack.Offline
        else -> Lack.Loading
    }
}

/**
 * Loads one picture after the other, always the one that is needed most. When the user chooses another time, it does not finish the
 * picture that it is working on.
 *
 * @param saved the names of the files that are on the phone, now and after every change.
 * @param load gets a file from the phone or from the source.
 * @param discard a file that is not a picture.
 * @param onOutdated the source does not have a picture any more that is in our list.
 */
internal class GlobeLoader(
    private val saved: Flow<Set<String>>,
    private val load: suspend (GlobeFrame) -> File,
    private val discard: suspend (GlobeFrame) -> Unit,
    private val computation: CoroutineDispatcher,
    private val onOutdated: suspend () -> Unit,
    private val decode: (File) -> GlobePicture = ::decodeValues,
) {
    private val mutablePictures = MutableStateFlow(LoadedPictures())
    val pictures: StateFlow<LoadedPictures> = mutablePictures

    /** Works until it is cancelled. Then the pictures leave the memory. */
    suspend fun run(demands: Flow<GlobeDemand?>): Unit = coroutineScope {
        try {
            launch { saved.collect { names -> mutablePictures.update { it.copy(saved = names) } } }
            var latest: GlobeDemand? = null
            combine(demands, pictures.filter { it.saved != null }) { demand, pictures ->
                latest = demand
                demand?.next(pictures.progress) to pictures.attempt
            }.distinctUntilChanged().collectLatest { (task, _) ->
                if (task == null) return@collectLatest
                val change = work(task)
                latest?.let { demand -> mutablePictures.update { change(it).withoutUnused(demand) } }
            }
        } finally {
            mutablePictures.value = LoadedPictures()
        }
    }

    /** What has failed before gets another chance. */
    fun retry() = mutablePictures.update {
        if (it.failed.isEmpty() && !it.isBroken) it else it.copy(failed = emptyMap(), isBroken = false, attempt = it.attempt + 1)
    }

    private suspend fun work(task: GlobeTask): (LoadedPictures) -> LoadedPictures {
        val name = task.frame.file
        var picture: GlobePicture? = null
        val result = refreshing {
            val file = try {
                load(task.frame)
            } catch (e: HttpStatusException) {
                if (e.status == NOT_FOUND) onOutdated()
                throw e
            }
            if (task is GlobeTask.Open) picture = open(file, task.frame)
            RefreshResult.Updated
        }
        return { old ->
            when (result) {
                is RefreshResult.Failed -> old.copy(failed = old.failed + (name to result.reason), isBroken = true)
                else -> old.copy(
                    opened = picture?.let { old.opened + (name to it) } ?: old.opened,
                    saved = old.saved.orEmpty() + name,
                    isBroken = false,
                )
            }
        }
    }

    private suspend fun open(file: File, frame: GlobeFrame): GlobePicture = withContext(computation) {
        try {
            decode(file)
        } catch (_: IOException) {
            discard(frame)
            // The same as an answer of a source that cannot be read.
            throw IllegalArgumentException("Not a picture of the globe")
        }
    }

    /** The pictures of another layer or an earlier forecast stay until the one for the screen is there. */
    private fun LoadedPictures.withoutUnused(demand: GlobeDemand): LoadedPictures {
        val frames = demand.forecast.layers.getValue(demand.layer).frames
        val near = demand.near.mapTo(HashSet()) { it.file }
        val far = if (frames[demand.index].file in opened) opened.keys - near else frames.mapTo(HashSet()) { it.file } - near
        return copy(opened = opened - far)
    }

    private companion object {
        const val NOT_FOUND = 404
    }
}

private fun decodeValues(file: File) =
    GlobePicture.decode(ImageDecoder.createSource(file), GlobePicture.VALUES_WIDTH, GlobePicture.VALUES_HEIGHT)
