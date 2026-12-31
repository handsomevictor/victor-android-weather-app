package io.github.handsomevictor.weather.data.remote

import io.github.handsomevictor.weather.nextRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class LimitedHttpTest {
    private val server = MockWebServer()

    @BeforeEach
    fun start() = server.start()

    @AfterEach
    fun stop() = server.close()

    private fun TestScope.http(
        pauseOn: Set<Int> = setOf(429), client: OkHttpClient = OkHttpClient(), hasNetwork: () -> Boolean = { true },
    ) = LimitedHttp(
        client = client,
        limiter = RequestLimiter(MemoryLimiterStore(), 30, 2_000, now = { currentTime }, uptime = { currentTime }),
        now = { currentTime },
        uptime = { currentTime },
        pauseOn = pauseOn,
        hasNetwork = hasNetwork,
    )

    @Test
    fun `the same address is requested once a minute`() = runTest {
        server.enqueue(MockResponse(body = "first"))
        server.enqueue(MockResponse(body = "second"))
        val http = http()
        val url = server.url("/a")
        assertEquals(listOf("first", "first"), List(2) { async { http.get(url).text } }.awaitAll())
        assertEquals(1, server.requestCount)
        advanceTimeBy(60_001)
        assertEquals("second", http.get(url).text)
    }

    @Test
    fun `an earlier answer is no answer when there is no network`() = runTest {
        server.enqueue(MockResponse(body = "first"))
        var hasNetwork = true
        val http = http { hasNetwork }
        val url = server.url("/a")
        assertEquals("first", http.get(url).text)
        hasNetwork = false
        assertThrows<NoNetworkException> { http.get(url) }
        assertEquals(0, currentTime)
        hasNetwork = true
        assertEquals("first", http.get(url).text)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `server errors are tried again, three times at most`() = runTest {
        repeat(4) { server.enqueue(MockResponse(code = 503)) }
        assertEquals(503, assertThrows<HttpStatusException> { http().get(server.url("/a")) }.status)
        assertEquals(4, server.requestCount)
        assertEquals(7_000, currentTime)
    }

    @Test
    fun `somebody who can ask another source wants fewer attempts`() = runTest {
        repeat(3) { server.enqueue(MockResponse(code = 503)) }
        assertThrows<HttpStatusException> { http().get(server.url("/a"), retries = 1) }
        assertEquals(2, server.requestCount)
        assertEquals(1_000, currentTime)
        assertThrows<HttpStatusException> { http().get(server.url("/a"), retries = 0) }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a silent source is not asked again by somebody who can ask another one`() = runTest {
        repeat(5) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()) }
        val quick = http(client = OkHttpClient.Builder().readTimeout(Duration.ofMillis(200)).build())
        assertThrows<SocketTimeoutException> { quick.get(server.url("/a"), retries = 1) }
        assertThrows<SocketTimeoutException> { quick.stream(server.url("/b"), retries = 1) { it.code } }
        assertEquals(2, server.requestCount)
        assertEquals(0, currentTime)
        // Without another source, a second attempt is better than nothing.
        server.enqueue(MockResponse(body = "late"))
        assertEquals("late", quick.get(server.url("/c")).text)
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `a network that never answers is asked only once`() = runTest {
        repeat(4) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()) }
        val impatient = OkHttpClient.Builder().callTimeout(Duration.ofMillis(200)).build()
        assertThrows<InterruptedIOException> { http(client = impatient).get(server.url("/a")) }
        assertEquals(1, server.requestCount)
        assertEquals(0, currentTime)
    }

    @Test
    fun `only Android knows whether there is no network, or no way to this source`() = runTest {
        server.close()
        var hasNetwork = true
        val http = http { hasNetwork }
        val url = server.url("/a")
        suspend fun failures() = listOf(assertThrows<IOException> { http.get(url) }, assertThrows<IOException> { http.status(url, headersOf()) })
        assertTrue(failures().none { it is NoNetworkException })
        hasNetwork = false
        assertTrue(failures().all { it is NoNetworkException })
    }

    @Test
    fun `an answer is an answer, also when the network is gone after it`() = runTest {
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(code = 429))
        val http = http { false }
        assertThrows<HttpStatusException> { http.get(server.url("/a")) }
        assertThrows<TooManyRequestsException> { http.status(server.url("/a"), headersOf()) }
        assertThrows<RequestRefusedException> { http.get(server.url("/a")) }
    }

    @Test
    fun `a wrong request and a 429 are not tried again`() = runTest {
        server.enqueue(MockResponse(code = 400))
        server.enqueue(MockResponse(code = 429))
        val http = http()
        assertThrows<HttpStatusException> { http.get(server.url("/a")) }
        assertThrows<TooManyRequestsException> { http.get(server.url("/b")) }
        assertThrows<RequestRefusedException> { http.get(server.url("/c")) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `another client keeps the limits of the source`() = runTest {
        server.enqueue(MockResponse(code = 429))
        val http = http()
        val patient = http.with(OkHttpClient())
        assertThrows<TooManyRequestsException> { patient.get(server.url("/a")) }
        assertThrows<RequestRefusedException> { http.get(server.url("/b")) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a source can ask for a pause with another status`() = runTest {
        repeat(2) { server.enqueue(MockResponse(code = 403)) }
        assertThrows<HttpStatusException> { http().get(server.url("/a")) }
        val http = http(pauseOn = setOf(403, 429))
        assertThrows<TooManyRequestsException> { http.get(server.url("/a")) }
        assertThrows<RequestRefusedException> { http.get(server.url("/b")) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `every retry of a large answer asks again what is still missing`() = runTest {
        val text = "abcdefghij".repeat(1_000)
        server.enqueue(MockResponse.Builder().body(text).onResponseBody(SocketEffect.CloseSocket()).build())
        server.enqueue(MockResponse(body = "the rest"))
        val loaded = Buffer()
        val result = http().stream(server.url("/file"), headers = { headersOf("Range", "bytes=${loaded.size}-") }) { response ->
            val source = response.body.source()
            while (source.read(loaded, 1_000) >= 0) Unit
            "read"
        }
        assertEquals("read", result)
        server.nextRequest()
        val before = server.nextRequest().headers["Range"]!!.removePrefix("bytes=").removeSuffix("-").toInt()
        assertTrue(before in 1..<text.length, "$before")
        assertEquals(text.take(before) + "the rest", loaded.readUtf8())
        assertEquals(1_000, currentTime)
    }

    @Test
    fun `a large answer has the same errors as a small one`() = runTest {
        server.enqueue(MockResponse(code = 404))
        server.enqueue(MockResponse(code = 429))
        val http = http()
        suspend fun load() = http.stream(server.url("/file"), { headersOf() }) { it.code }
        assertEquals(404, assertThrows<HttpStatusException> { load() }.status)
        assertThrows<TooManyRequestsException> { load() }
        assertThrows<RequestRefusedException> { load() }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `reading has ended when a cancelled download returns`() = runTest {
        // One byte at once, and then nothing for a minute.
        server.enqueue(MockResponse.Builder().body("12").throttleBody(1, 1, TimeUnit.MINUTES).build())
        val started = CompletableDeferred<Unit>()
        var isReading = false
        val download = launch {
            http().stream(server.url("/file"), { headersOf() }) { response ->
                isReading = true
                started.complete(Unit)
                try { response.body.source().readUtf8() } finally { isReading = false }
            }
        }
        started.await()
        download.cancelAndJoin()
        assertFalse(isReading)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a picture arrives byte for byte, and is not remembered`() = runTest {
        val picture = ByteArray(300_000) { (it * 31).toByte() }
        repeat(2) { server.enqueue(MockResponse.Builder().body(Buffer().write(picture)).build()) }
        val http = http()
        repeat(2) { assertArrayEquals(picture, http.bytes(server.url("/a.png"))) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a text comes with its version, and is only remembered when it should be`() = runTest {
        repeat(3) { server.enqueue(MockResponse.Builder().body("$it").setHeader("ETag", "\"v$it\"").build()) }
        val http = http()
        assertEquals(listOf("0", "1"), List(2) { http.get(server.url("/a"), isKept = false).text })
        assertEquals(listOf("\"v2\"", "\"v2\""), List(2) { http.get(server.url("/a")).etag })
        assertEquals(3, server.requestCount)
    }

    /** Closing waits for the rest that nobody has read. On the main thread Android ends the app for that. */
    @Test
    fun `an answer is never closed on the thread of the caller`() = runTest {
        val closing = CopyOnWriteArrayList<Thread>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val body = object : ForwardingSource(response.body.source()) {
                override fun close() {
                    closing += Thread.currentThread()
                    super.close()
                }
            }
            response.newBuilder().body(body.buffer().asResponseBody()).build()
        }.build()
        val http = http(client = client)
        for (code in listOf(200, 404, 401, 429)) server.enqueue(MockResponse(code = code, body = "something"))
        assertEquals("something", http.get(server.url("/a")).text)
        assertEquals(404, assertThrows<HttpStatusException> { http.get(server.url("/b")) }.status)
        assertEquals(401, http.status(server.url("/c"), headersOf()))
        assertThrows<TooManyRequestsException> { http.status(server.url("/d"), headersOf()) }
        assertEquals(4, closing.size)
        assertFalse(Thread.currentThread() in closing)
    }
}
