package io.github.handsomevictor.weather.data.remote

import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.pair
import io.kotest.property.checkAll
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** @param saving how long each save takes, over and over again. */
class MemoryLimiterStore(var state: LimiterState = LimiterState(), private val saving: List<Int> = listOf(0)) : LimiterStore {
    private var saves = 0

    override suspend fun load() = state
    override suspend fun save(state: LimiterState) {
        delay(saving[saves++ % saving.size].toLong())
        this.state = state
    }
}

class RequestLimiterTest {
    private val start = 1_800_000_000_000L
    private val minute = 60_000L

    private fun TestScope.limiter(store: LimiterStore = MemoryLimiterStore(), perMinute: Int = 30, perDay: Int = 2_000, atOnce: Int = 1) =
        RequestLimiter(store, perMinute, perDay, now = { start + currentTime }, uptime = { currentTime }, atOnce = atOnce)

    @Tag("core")
    @Test
    fun `any order of requests stays within the number at a time and the limit of every minute`() = runBlocking<Unit> {
        val calls = Arb.list(Arb.pair(Arb.int(0..5_000), Arb.int(0..3_000)), 1..60)
        checkAll(Arb.int(1..12), calls, Arb.list(Arb.int(0..3_000), 1..5), Arb.int(1..5)) { perMinute, requests, saving, atOnce ->
            runTest {
                val limiter = limiter(MemoryLimiterStore(saving = saving), perMinute = perMinute, atOnce = atOnce)
                val starts = mutableListOf<Long>()
                var active = 0
                var arrival = 0L
                requests.map { (gap, length) ->
                    arrival += gap
                    val at = arrival
                    launch {
                        delay(at)
                        limiter.run {
                            starts += currentTime
                            active++
                            assertTrue(active <= atOnce)
                            delay(length.toLong())
                            active--
                        }
                    }
                }.joinAll()
                assertEquals(requests.size, starts.size)
                starts.windowed(perMinute + 1).forEach { assertTrue(it.last() - it.first() >= minute) }
            }
        }
    }

    @Test
    fun `a 429 stops all requests for 15 minutes, also after a restart`() = runTest {
        val store = MemoryLimiterStore()
        assertThrows<TooManyRequestsException> { limiter(store).run { throw TooManyRequestsException() } }

        delay(15 * minute - 1)
        val restarted = limiter(store)
        val refused = assertThrows<RequestRefusedException> { restarted.run { error("must not be sent") } }
        assertEquals(start + 15 * minute, refused.until)
        delay(1)
        assertEquals("sent", restarted.run { "sent" })
    }

    @Test
    fun `with several at a time, all are counted, and a 429 stops the next ones`() = runTest {
        val store = MemoryLimiterStore(saving = listOf(5, 50))
        val limiter = limiter(store, perDay = 7, atOnce = 3)
        val began = mutableListOf<Long>()
        val results = List(6) { number ->
            async {
                runCatching {
                    limiter.run {
                        began += currentTime
                        delay(1_000)
                        if (number == 0) throw TooManyRequestsException()
                    }
                }
            }
        }.awaitAll()
        assertTrue(began.size in 3..5 && began.take(3).last() < 1_000, "$began")
        assertTrue(results.first().exceptionOrNull() is TooManyRequestsException)
        assertTrue(results.last().exceptionOrNull() is RequestRefusedException)
        // The pause did not take away what the others have counted.
        delay(15 * minute)
        repeat(7 - began.size) { limiter.run { } }
        assertThrows<RequestRefusedException> { limiter.run { error("must not be sent") } }
    }

    @Test
    fun `a restart of the app does not forget the requests of the last minute`() = runBlocking<Unit> {
        checkAll(Arb.int(1..8), Arb.list(Arb.pair(Arb.int(0..40_000), Arb.boolean()), 1..40)) { perMinute, requests ->
            runTest {
                val store = MemoryLimiterStore()
                var limiter = limiter(store, perMinute)
                val starts = requests.map { (gap, restart) ->
                    delay(gap.toLong())
                    if (restart) limiter = limiter(store, perMinute)
                    limiter.run { currentTime }
                }
                starts.windowed(perMinute + 1).forEach { assertTrue(it.last() - it.first() >= minute) }
            }
        }
    }

    @Test
    fun `the daily limit starts again on the next day`() = runTest {
        val limiter = limiter(perDay = 3)
        repeat(3) { limiter.run { } }
        val refused = assertThrows<RequestRefusedException> { limiter.run { error("must not be sent") } }
        delay(refused.until - start - currentTime)
        limiter.run { }
    }

    @Test
    fun `a clock that was set back cannot block the requests for long`() = runTest {
        val store = MemoryLimiterStore(LimiterState(pausedUntil = start + 1_000 * minute))
        assertEquals("sent", limiter(store).run { "sent" })
    }
}
