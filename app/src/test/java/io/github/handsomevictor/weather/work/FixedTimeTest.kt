package io.github.handsomevictor.weather.work

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class FixedTimeTest {
    private fun day(now: String): List<String> {
        var time = Instant.parse(now)
        return List(FixedTime.entries.size) { FixedTime.nextAfter(time).also { next -> time = next }.toString() }
    }

    @Test
    fun `in winter France is one hour ahead of UTC`() = assertEquals(
        listOf("05:05", "05:20", "09:05", "15:05", "15:20", "21:05").map { "2026-12-23T$it:00Z" }, day("2026-12-23T00:00:00Z"),
    )

    @Test
    fun `in summer it is two hours ahead`() = assertEquals(
        listOf("04:05", "04:20", "08:05", "14:05", "14:20", "20:05").map { "2026-07-01T$it:00Z" }, day("2026-07-01T00:00:00Z"),
    )

    @Test
    fun `a time that has just come is planned for the next day`() {
        val now = Instant.parse("2026-12-23T05:05:00Z")
        assertEquals(Instant.parse("2026-12-24T05:05:00Z"), FixedTime.Morning.nextAfter(now))
        assertEquals(Instant.parse("2026-12-23T05:05:00Z"), FixedTime.Morning.nextAfter(now - Duration.ofMillis(1)))
        assertEquals(Instant.parse("2026-12-23T05:20:00Z"), FixedTime.nextAfter(now))
    }

    @Test
    fun `the clock in France changes on the last Sunday of March and of October`() {
        // 06:05 in France: 23 hours after the last one in spring, 25 in autumn.
        assertEquals(Instant.parse("2026-03-29T04:05:00Z"), FixedTime.Morning.nextAfter(Instant.parse("2026-03-28T05:05:00Z")))
        assertEquals(Instant.parse("2026-10-25T05:05:00Z"), FixedTime.Morning.nextAfter(Instant.parse("2026-10-24T04:05:00Z")))
    }
}
