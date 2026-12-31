package io.github.handsomevictor.weather.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** When several ask for the same thing at the same time, the others wait for the first one. Then they look whether it is there. */
class OnlyOnce {
    private val running = ConcurrentHashMap<String, Mutex>()

    /** @param work has to look first whether somebody else has done it. */
    suspend fun <T> run(key: String, work: suspend () -> T): T {
        val turn = running.computeIfAbsent(key) { Mutex() }
        return try {
            turn.withLock { work() }
        } finally {
            // Who has stopped waiting must not take it away from the one who still works.
            if (!turn.isLocked) running.remove(key, turn)
        }
    }
}
