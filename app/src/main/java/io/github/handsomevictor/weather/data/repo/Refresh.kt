package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.RequestRefusedException
import io.github.handsomevictor.weather.data.remote.TooManyRequestsException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant

/** What happened when data was refreshed. Old data always stays when it failed. */
sealed interface RefreshResult {
    data object Updated : RefreshResult

    /** The saved data is still new enough, nothing was requested. */
    data object StillFresh : RefreshResult

    data class Failed(val reason: FailureReason) : RefreshResult
}

enum class FailureReason {
    /** The phone has no network. */
    NoConnection,

    /** There is a network, but no answer from the source. */
    Unreachable,
    SourceError,
    Paused,
    UnreadableAnswer,
}

/** How long saved data counts as fresh. Older data is still shown. */
enum class CacheLifetime(val duration: Duration) {
    Forecast(Duration.ofHours(1)),
    Observation(Duration.ofMinutes(10)),
    Stations(Duration.ofDays(7)),
    Geocode(Duration.ofDays(30)),
    Seasonal(Duration.ofHours(24)),
    ;

    fun isFresh(fetchedAt: Instant, now: Instant): Boolean = isNewer(fetchedAt, now, duration)
}

/** A time in the future means that the clock was changed, so that data does not count as new. */
internal fun isNewer(fetchedAt: Instant, now: Instant, maxAge: Duration): Boolean =
    fetchedAt <= now && Duration.between(fetchedAt, now) < maxAge

/** Runs a refresh and turns the expected errors into a result. */
internal suspend fun refreshing(block: suspend () -> RefreshResult): RefreshResult = try {
    block()
} catch (_: RequestRefusedException) {
    RefreshResult.Failed(FailureReason.Paused)
} catch (_: TooManyRequestsException) {
    RefreshResult.Failed(FailureReason.Paused)
} catch (_: HttpStatusException) {
    RefreshResult.Failed(FailureReason.SourceError)
} catch (_: NoNetworkException) {
    RefreshResult.Failed(FailureReason.NoConnection)
} catch (_: IOException) {
    RefreshResult.Failed(FailureReason.Unreachable)
} catch (_: SerializationException) {
    RefreshResult.Failed(FailureReason.UnreadableAnswer)
} catch (_: IllegalArgumentException) {
    RefreshResult.Failed(FailureReason.UnreadableAnswer)
} catch (_: DateTimeException) {
    RefreshResult.Failed(FailureReason.UnreadableAnswer)
} catch (_: ArithmeticException) {
    RefreshResult.Failed(FailureReason.UnreadableAnswer)
}
