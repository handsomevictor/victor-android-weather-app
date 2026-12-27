package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceArchive.Memory
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.milliseconds

class VigilanceArchiveTest {
    private val clock = object : Clock() {
        var time: Instant = Instant.EPOCH
        override fun instant() = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }
    private val server = MockWebServer()

    private val remote = FakeArchive()
    private val archive by lazy {
        val now = { clock.time.toEpochMilli() }
        val limiter = RequestLimiter(MemoryLimiterStore(), perMinute = 30, perDay = 2_000, now = now, uptime = now)
        val http = LimitedHttp(OkHttpClient(), limiter, now, now, firstPause = 1.milliseconds)
        val short = Duration.ofMillis(300)
        VigilanceArchive(http, server.url("/store/"), server.url("/"), testJson, clock, hurry = short, longestForTexts = short)
    }

    @BeforeEach
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = remote.answer(request)
        }
        server.start()
    }

    @AfterEach
    fun stop() = server.close()

    private fun publish(folder: String, map: String? = null, texts: String? = null) =
        remote.publish(folder, map?.let { "2026-10-20_$it" }, texts?.let { "2026-10-20_$it" })

    private fun requested(): List<String> = remote.takeRequests()

    private fun at(time: String) {
        clock.time = Instant.parse("2026-10-${time}Z")
    }

    @Test
    fun `the newest bulletin once, then only the list`() = runBlocking<Unit> {
        publish("2026/10/20/080009", map = "1401")
        publish("2026/10/20/140145", map = "1401")
        at("20T14:10:00")
        val first = archive.bulletin(Memory())
        assertEquals(Instant.parse("2026-10-20T14:01:48Z"), first.news?.updatedAt)
        assertEquals(Memory(map = "2026/10/20/140145"), first.memory)
        assertEquals("2026/10/20/140145/CDP_CARTE_EXTERNE.json", requested().last())

        at("20T14:40:00")
        val second = archive.bulletin(first.memory)
        assertNull(second.news)
        assertEquals(listOf("2026/10/20/"), requested())

        publish("2026/10/20/170850", map = "1708")
        at("20T17:10:00")
        val third = archive.bulletin(second.memory)
        assertEquals(Instant.parse("2026-10-20T17:08:53Z"), third.news?.updatedAt)
        assertEquals(listOf("2026/10/20/", "2026/10/20/170850/CDP_CARTE_EXTERNE.json"), requested())
    }

    @Test
    fun `after midnight the newest one is from the day before`() = runBlocking<Unit> {
        publish("2026/10/20/200110", map = "2001")
        at("21T00:20:00")
        val answer = archive.bulletin(Memory())
        assertEquals("2026/10/20/200110", answer.memory.map)
        requested()

        at("21T00:50:00")
        assertNull(archive.bulletin(answer.memory).news)
        assertEquals(listOf("2026/10/21/", "2026/10/20/"), requested())
    }

    @Test
    fun `a folder without a map is tried until it is old enough`() = runBlocking<Unit> {
        publish("2026/10/20/140145", map = "1401")
        publish("2026/10/20/144500", texts = "1401")
        at("20T14:50:00")
        val first = archive.bulletin(Memory())
        assertEquals("2026/10/20/140145", first.memory.map)

        // The map can still come.
        requested()
        at("20T15:00:00")
        val second = archive.bulletin(first.memory)
        assertEquals(listOf("2026/10/20/", "2026/10/20/144500/CDP_CARTE_EXTERNE.json"), requested())
        at("20T15:20:00")
        val third = archive.bulletin(second.memory)
        assertEquals(listOf("2026/10/20/", "2026/10/20/144500/CDP_CARTE_EXTERNE.json"), requested())
        assertEquals(setOf("2026/10/20/144500"), third.memory.withoutMap)
        at("20T15:40:00")
        archive.bulletin(third.memory)
        assertEquals(listOf("2026/10/20/"), requested())

        publish("2026/10/20/170850", map = "1708")
        at("20T17:10:00")
        assertEquals(Memory(map = "2026/10/20/170850"), archive.bulletin(third.memory).memory)
    }

    @Test
    fun `newer texts for the same map are found once`() = runBlocking<Unit> {
        publish("2026/10/20/140145", map = "1401", texts = "1401")
        at("20T14:10:00")
        val bulletin = archive.bulletin(Memory())
        val first = archive.texts(bulletin.memory)
        assertEquals(Instant.parse("2026-10-20T14:00:00Z"), first.news?.madeFor)
        assertEquals("2026/10/20/140145", first.memory.texts)

        publish("2026/10/20/150000", texts = "1708")
        at("20T15:40:00")
        val second = archive.texts(archive.bulletin(first.memory).memory)
        assertEquals(Instant.parse("2026-10-20T17:00:00Z"), second.news?.madeFor)

        at("20T16:10:00")
        requested()
        val third = archive.texts(archive.bulletin(second.memory).memory)
        assertNull(third.news)
        assertEquals(listOf("2026/10/20/"), requested())
    }

    @Test
    fun `without texts the archive is not asked again and again`() = runBlocking<Unit> {
        publish("2026/10/20/140145", map = "1401")
        at("20T15:00:00")
        val first = archive.texts(archive.bulletin(Memory()).memory)
        assertNull(first.news)
        requested()
        at("20T15:30:00")
        assertNull(archive.texts(first.memory).news)
        assertEquals(listOf("2026/10/20/"), requested())
        assertNull(archive.texts(Memory()).news)
    }

    @Test
    fun `the page helps when the store does not answer`() = runBlocking<Unit> {
        remote.isStoreBroken = true
        publish("2026/10/20/080009", map = "1401")
        publish("2026/10/20/170850", map = "1708")
        at("20T17:20:00")
        val first = archive.bulletin(Memory())
        assertEquals("2026/10/20/170850", first.memory.map)
        assertEquals(
            listOf("2026/10/20/", "page: 2026/10/20/", "page: 2026/10/19/", "page: 2026/10/20/170850/CDP_CARTE_EXTERNE.json"),
            requested(),
        )

        // Its answers come from several memories, and one can still be without the newest folder.
        remote.files.keys.removeIf { it.startsWith("2026/10/20/170850") }
        at("20T17:22:00")
        val second = archive.bulletin(first.memory)
        assertNull(second.news)
        assertEquals("2026/10/20/170850", second.memory.map)
    }

    @Test
    fun `nobody waits long for an archive that is down`() = runBlocking<Unit> {
        remote.isDown = true
        at("20T14:10:00")
        val day = "2026/10/20/"
        assertThrows<IOException> { runBlocking { archive.bulletin(Memory()) } }
        assertEquals(listOf(day, day, "page: $day", "page: $day"), requested())
        assertThrows<IOException> { runBlocking { archive.bulletin(Memory(), isInHurry = true) } }
        assertEquals(listOf(day, "page: $day"), requested())
        // A short look is enough when it works again.
        remote.isDown = false
        publish("2026/10/20/080009", map = "1401")
        assertEquals("2026/10/20/080009", archive.bulletin(Memory(), isInHurry = true).memory.map)
    }

    @Test
    fun `a short look ends also when there is no answer at all, and so does the wait for the texts`() = runBlocking<Unit> {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()
        }
        at("20T14:10:00")
        val start = System.nanoTime()
        assertThrows<IOException> { runBlocking { archive.bulletin(Memory(), isInHurry = true) } }
        assertThrows<IOException> { runBlocking { archive.texts(Memory(map = "2026/10/20/140145")) } }
        assertTrue(Duration.ofNanos(System.nanoTime() - start) < Duration.ofSeconds(5))
    }

    @Test
    fun `an archive without any bulletin, and one that does not work`() = runBlocking<Unit> {
        at("20T14:10:00")
        assertNull(archive.bulletin(Memory()).news)
        server.close()
        at("20T14:20:00")
        assertThrows<IOException> { runBlocking { archive.bulletin(Memory()) } }
    }
}
