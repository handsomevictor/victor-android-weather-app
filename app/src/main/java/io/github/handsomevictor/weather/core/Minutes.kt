package io.github.handsomevictor.weather.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The time now, and again in every new minute, for everything that changes without new data. It also
 * notices within seconds that the user has changed the clock.
 */
fun Clock.minutes(): Flow<Instant> = flow {
    while (true) {
        val now = instant()
        emit(now)
        delay((60_000 - now.toEpochMilli().mod(60_000L)).coerceAtMost(10_000))
    }
}.distinctUntilChangedBy { it.truncatedTo(ChronoUnit.MINUTES) }
