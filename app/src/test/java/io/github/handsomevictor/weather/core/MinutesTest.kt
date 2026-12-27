package io.github.handsomevictor.weather.core

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MinutesTest {
    private class TestClock(private val time: () -> Instant) : Clock() {
        override fun instant() = time()
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    @Test
    fun `speaks at once and then at the start of every minute`() = runTest {
        val start = Instant.parse("2026-12-23T12:00:47.250Z")
        val clock = TestClock { start.plusMillis(currentTime) }
        assertEquals(
            listOf("2026-12-23T12:00:47.250Z", "2026-12-23T12:01:00Z", "2026-12-23T12:02:00Z"),
            clock.minutes().take(3).map { it.toString() }.toList(),
        )
    }

    @Test
    fun `notices a changed clock within ten seconds`() = runTest {
        val start = Instant.parse("2026-12-23T12:00:00Z")
        val clock = TestClock { start.plusMillis(currentTime).plusSeconds(if (currentTime > 5_000) 3_600 else 0) }
        assertEquals("2026-12-23T13:00:10Z", clock.minutes().take(2).toList().last().toString())
        assertEquals(10_000, currentTime)
    }
}
