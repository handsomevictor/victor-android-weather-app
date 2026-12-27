package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.nextRequest
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

class PublicAlertServerTest {
    private val server = MockWebServer()
    private val cell = Cell.of(GridPoint.of(43.08, -79.07))
    private val alerts by lazy {
        val limiter = RequestLimiter(MemoryLimiterStore(), perMinute = 30, perDay = 2_000, now = { 0 }, uptime = { 0 })
        PublicAlertServer(LimitedHttp(OkHttpClient(), limiter, { 0 }, { 0 }, firstPause = 1.milliseconds), server.url("/"), testJson)
    }

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    @Test
    fun `the server only learns the half degree around a place`() = runBlocking<Unit> {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.FRANCE)
        try {
            server.enqueue(MockResponse(body = """["a", "b"]"""))
            assertEquals(setOf("a", "b"), alerts.messagesIn(cell))
            assertEquals("/alert/area?min_lat=42.95&max_lat=43.55&min_lon=-79.55&max_lon=-78.95", server.nextRequest().target)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `a message comes from another address of the server`() = runBlocking<Unit> {
        server.enqueue(MockResponse(302, headersOf("Location", "/media/a.xml")))
        server.enqueue(MockResponse(body = messageText(infoText())))
        assertEquals("m1", alerts.message("a", cell)?.id)
        assertEquals("/alert/a", server.nextRequest().target)
        assertEquals("/media/a.xml", server.nextRequest().target)
    }

    @Test
    fun `a message that was just deleted, or is only a test, is nothing`() = runBlocking<Unit> {
        server.enqueue(MockResponse(404))
        assertNull(alerts.message("a", cell))
        server.enqueue(MockResponse(body = messageText(infoText(), status = "Test")))
        assertNull(alerts.message("b", cell))
        server.enqueue(MockResponse(body = "Bad gateway"))
        assertThrows<IllegalArgumentException> { runBlocking { alerts.message("c", cell) } }
    }

    @Test
    fun `countries with an official source that works`() = runBlocking<Unit> {
        fun source(country: String, isOfficial: Boolean, status: String) =
            """{"name": "a", "source_is_official": $isOfficial, "cap_alert_feed_status": "$status", "authorityCountry": "$country"}"""
        val sources = listOf(
            source("ch", true, "operating"),
            source("ch", true, "redundant to another one"),
            source("us", true, "redundant to another one"),
            source("de", false, "operating"),
        )
        server.enqueue(MockResponse(body = """{"results": $sources}"""))
        assertEquals(setOf("CH"), alerts.countriesWithAlerts(setOf("US", "CH", "DE", "RE")))
        assertEquals(
            "/sources/area_status?country_codes=ch&country_codes=de&country_codes=re&country_codes=us",
            server.nextRequest().target,
        )
    }
}
