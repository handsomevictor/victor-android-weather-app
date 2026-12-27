package io.github.handsomevictor.weather.data.repo

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.time.Instant

@Tag("core")
class CacheLifetimeTest {
    @ParameterizedTest
    @EnumSource(CacheLifetime::class)
    fun `data is fresh until its time is over`(lifetime: CacheLifetime) {
        val now = Instant.parse("2026-12-23T12:00:00Z")
        assertTrue(lifetime.isFresh(now, now))
        assertTrue(lifetime.isFresh(now - lifetime.duration + Duration.ofMillis(1), now))
        assertFalse(lifetime.isFresh(now - lifetime.duration, now))
        assertFalse(lifetime.isFresh(now.plusMillis(1), now), "the clock was set back")
    }
}
