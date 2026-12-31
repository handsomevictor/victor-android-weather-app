package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.data.remote.ecmwf.sizeOf
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.refreshing
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil

/** How far the pictures of all days are. */
@Immutable
internal data class GlobeDownload(val phase: Phase, val total: Int, val missing: Int, /** Of what is missing. */ val megabytes: Int) {
    enum class Phase {
        Possible, Running,

        /** It goes on when there is a network again. */
        Waiting,

        /** Some pictures did not come. */
        Incomplete, Done,
    }
}

internal fun globeDownload(
    forecast: GlobeForecast, saved: Set<String>, isRunning: Boolean, isWanted: Boolean, isOffline: Boolean, problem: FailureReason?,
): GlobeDownload {
    val all = forecast.files
    val missing = all - saved
    val phase = when {
        missing.isEmpty() -> GlobeDownload.Phase.Done
        isWanted && isOffline -> GlobeDownload.Phase.Waiting
        isRunning -> GlobeDownload.Phase.Running
        problem != null -> GlobeDownload.Phase.Incomplete
        else -> GlobeDownload.Phase.Possible
    }
    return GlobeDownload(phase, all.size, missing.size, ceil(forecast.sizeOf(missing) / 1e6).toInt())
}

private val GlobeForecast.files: Set<String> get() = layers.values.flatMapTo(LinkedHashSet()) { pictures -> pictures.frames.map { it.file } }

/** What is not on the phone. The [layer] on the screen comes first, and there the times that are close to now. */
internal fun GlobeForecast.missing(saved: Set<String>, layer: GlobeLayer, now: Instant): List<GlobeFrame> =
    layers.entries.sortedBy { it.key != layer }.flatMap { (_, pictures) ->
        pictures.frames.filter { it.file !in saved }.sortedBy { (it.valid.epochSecond - now.epochSecond).let { seconds -> if (seconds < 0) -seconds else seconds } }
    }

/**
 * Loads all of them, several at the same time. One that nobody has does not stop the others, but when none comes any more, it does not go on.
 *
 * @return why some of them did not come, or null.
 */
internal suspend fun downloadAll(frames: List<GlobeFrame>, load: suspend (GlobeFrame) -> Unit): FailureReason? {
    val waiting = ConcurrentLinkedQueue(frames)
    val failuresInARow = AtomicInteger()
    var problem: FailureReason? = null
    coroutineScope {
        repeat(AT_ONCE) {
            launch {
                while (true) {
                    val frame = waiting.poll() ?: break
                    val result = refreshing {
                        load(frame)
                        RefreshResult.Updated
                    }
                    if (result !is RefreshResult.Failed) {
                        failuresInARow.set(0)
                        continue
                    }
                    problem = result.reason
                    if (result.reason == FailureReason.NoConnection || failuresInARow.incrementAndGet() >= MOST_FAILURES) waiting.clear()
                }
            }
        }
    }
    return problem
}

private const val AT_ONCE = 4

/** Twice as many as are loaded at the same time. */
private const val MOST_FAILURES = 8
