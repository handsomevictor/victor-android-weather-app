package io.github.handsomevictor.weather.data.remote

import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** The part of the limits that has to survive a restart of the app. Times are epoch milliseconds. */
data class LimiterState(
    val day: Long = 0,
    val requestsToday: Int = 0,
    val pausedUntil: Long = 0,
    /** The requests of the last minute. */
    val recentStarts: List<Long> = emptyList(),
)

interface LimiterStore {
    suspend fun load(): LimiterState
    suspend fun save(state: LimiterState)
}

/** The source answered with HTTP 429. */
class TooManyRequestsException : IOException("The source asked for a pause")

/** The request was not sent, because of our own limits. */
class RequestRefusedException(val until: Long) : IOException("Not sent, to protect the source")

/**
 * Every request to one source goes through its limiter: one at a time, a limited number in any
 * minute and on any day, and a pause after HTTP 429. Our limits are far below those of the sources.
 *
 * @param atOnce more than one only for a source that is made for large downloads.
 */
class RequestLimiter(
    private val store: LimiterStore,
    private val perMinute: Int,
    private val perDay: Int,
    private val pause: Duration = 15.minutes,
    /** Epoch milliseconds. The user can change this clock. */
    private val now: () -> Long,
    /** Milliseconds that never go back. */
    private val uptime: () -> Long,
    atOnce: Int = 1,
) {
    private val running = Semaphore(atOnce)
    private val counting = Mutex()

    /** In [uptime]. Null until the ones from before the start of the app are loaded. */
    private var recentStarts: ArrayDeque<Long>? = null

    suspend fun <T> run(request: suspend () -> T): T = running.withPermit {
        counting.withLock { count() }
        try {
            request()
        } catch (e: TooManyRequestsException) {
            counting.withLock { store.save(store.load().copy(pausedUntil = now() + pause.inWholeMilliseconds)) }
            throw e
        }
    }

    /** Returns when the next request may start. */
    private suspend fun count() {
        val today = now() / 1.days.inWholeMilliseconds
        val saved = store.load()
        // A pause that is longer than possible comes from a clock that was set back.
        val state = saved.copy(
            day = today,
            requestsToday = if (saved.day == today) saved.requestsToday else 0,
            pausedUntil = saved.pausedUntil.takeIf { it <= now() + pause.inWholeMilliseconds } ?: 0,
        )
        if (state.pausedUntil > now()) throw RequestRefusedException(state.pausedUntil)
        if (state.requestsToday >= perDay) throw RequestRefusedException((today + 1).days.inWholeMilliseconds)

        // An age outside of the minute comes from a clock that was changed.
        val recent = recentStarts
            ?: ArrayDeque(state.recentStarts.map { uptime() - (now() - it).coerceIn(0, MINUTE) }.sorted()).also { recentStarts = it }
        waitForFreeMinute(recent)
        val counted = state.copy(
            requestsToday = state.requestsToday + 1,
            recentStarts = recent.map { now() - (uptime() - it) } + now(),
        )
        store.save(counted)
        // After saving, which can take a while: this is when the request really starts.
        recent.addLast(uptime())
    }

    private suspend fun waitForFreeMinute(recent: ArrayDeque<Long>) {
        while (true) {
            while (recent.isNotEmpty() && uptime() - recent.first() >= MINUTE) recent.removeFirst()
            if (recent.size < perMinute) return
            delay(recent.first() + MINUTE - uptime())
        }
    }

    private companion object {
        val MINUTE = 1.minutes.inWholeMilliseconds
    }
}
