package io.github.handsomevictor.weather.work

import io.github.handsomevictor.weather.core.RefreshInterval
import io.kotest.property.Arb
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class NextRefreshTest {
    private fun next(now: String, interval: RefreshInterval, zone: String = "Europe/Paris") =
        nextRefresh(Instant.parse(now), ZoneId.of(zone), interval).toString()

    @Test
    fun `it is at the full hour, or also at the half hour`() {
        for ((now, halfHour, hour, twoHours) in listOf(
            listOf("2026-12-23T12:02:00Z", "2026-12-23T12:30:00Z", "2026-12-23T13:00:00Z", "2026-12-23T14:00:00Z"),
            listOf("2026-12-23T12:33:00Z", "2026-12-23T13:00:00Z", "2026-12-23T13:00:00Z", "2026-12-23T14:00:00Z"),
            listOf("2026-12-23T12:59:59Z", "2026-12-23T13:00:00Z", "2026-12-23T13:00:00Z", "2026-12-23T14:00:00Z"),
        )) {
            assertEquals(halfHour, next(now, RefreshInterval.HalfHour), now)
            assertEquals(hour, next(now, RefreshInterval.Hour), now)
            assertEquals(twoHours, next(now, RefreshInterval.TwoHours), now)
        }
    }

    /** The clock on the wall counts, because the chart changes with it. India is five and a half hours ahead. */
    @Test
    fun `it is the full hour of the phone`() =
        assertEquals("2026-12-23T12:30:00Z", next("2026-12-23T12:02:00Z", RefreshInterval.Hour, "Asia/Kolkata"))

    @Test
    fun `it is never in the past, and never later than the interval`() = runBlocking<Unit> {
        val zones = Arb.element("Europe/Paris", "America/New_York", "Asia/Kolkata", "Asia/Kathmandu", "Australia/Lord_Howe")
        checkAll(Arb.long(1_700_000_000L..2_000_000_000L), zones, Arb.enum<RefreshInterval>()) { seconds, zone, interval ->
            val now = Instant.ofEpochSecond(seconds)
            val next = nextRefresh(now, ZoneId.of(zone), interval)
            assertTrue(next > now && next <= now + interval.duration, "$now $zone $interval -> $next")
        }
    }
}
