package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.fixture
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
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

class VigilanceApiTest {
    private val server = MockWebServer()
    private var time = 0L
    private val api by lazy {
        val limiter = RequestLimiter(MemoryLimiterStore(), perMinute = 30, perDay = 2_000, now = ::time, uptime = ::time)
        val http = LimitedHttp(OkHttpClient(), limiter, ::time, ::time, firstPause = 1.milliseconds)
        VigilanceApi(http, server.url("/public/"), testJson)
    }

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    private fun answer(status: Int, body: String = "", etag: String? = null) {
        val headers = if (etag == null) headersOf() else headersOf("ETag", etag)
        server.enqueue(MockResponse(status, headers, body))
        // Otherwise the client gives its last answer once more.
        time += 2.minutes.inWholeMilliseconds
    }

    @Test
    fun `the key goes into a header, and an unchanged bulletin is not sent again`() = runBlocking<Unit> {
        answer(200, fixture("vigilance/map_2026-10-20_1401.json"), etag = "a")
        val first = api.bulletin("k", etag = null)
        assertEquals(Instant.parse("2026-10-20T14:01:48Z"), first.bulletin?.updatedAt)
        assertEquals("a", first.etag)
        with(server.nextRequest()) {
            assertEquals("/public/DPVigilance/v1/cartevigilance/encours", target)
            assertEquals("k", headers["apikey"])
            assertNull(headers["If-None-Match"])
        }

        answer(304)
        val second = api.bulletin("k", etag = "a")
        assertNull(second.bulletin)
        assertEquals("a", second.etag)
        assertEquals("a", server.nextRequest().headers["If-None-Match"])
    }

    @Test
    fun `without a serious alert there are no texts, and that is no error`() = runBlocking<Unit> {
        answer(404)
        assertNull(api.texts("k"))
        assertEquals("/public/DPVigilance/v1/textesvigilance/encours", server.nextRequest().target)
        answer(200, fixture("vigilance/texts_2026-10-20_1401.json"))
        assertEquals(Instant.parse("2026-10-20T14:00:00Z"), api.texts("k")?.madeFor)
    }

    @Test
    fun `a refused key is told once, without another try`() = runBlocking<Unit> {
        for (status in listOf(401, 403)) {
            answer(status)
            assertEquals(status, assertThrows<HttpStatusException> { runBlocking { api.bulletin("k", etag = null) } }.status)
        }
        assertEquals(2, server.requestCount)
    }
}
