package io.github.handsomevictor.weather.data.repo

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.ecmwf.withAllTimes
import io.github.handsomevictor.weather.data.remote.globe.FoundForecast
import io.github.handsomevictor.weather.data.remote.globe.GlobeSource
import io.github.handsomevictor.weather.data.remote.globe.PublishedGlobe
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.remote.globe.writeGlobeManifest
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class GlobeRepositoryTest : RepositoryTestBase() {
    private val firstRun = fixture("globe/manifest.json")
    /** The times of its pictures are the same, only the names are new. */
    private val nextRun = firstRun.replace("2026-12-23T00:00:00Z", "2026-12-23T06:00:00Z").replace("2026122300", "2026122306")
    private val settings = GlobeSettings(
        PreferenceDataStoreFactory.create { ApplicationProvider.getApplicationContext<Context>().cacheDir.resolve("${UUID.randomUUID()}.preferences_pb") },
    )
    private val globe by lazy(::newGlobe)

    /** As after a new start of the app. */
    private fun newGlobe(): GlobeRepository {
        val folder = ApplicationProvider.getApplicationContext<Context>().cacheDir.resolve("globe")
        val files = GlobePictureFiles(folder, limit = 1_000, clock, Dispatchers.IO)
        return GlobeRepository(
            database.globeManifest(), { listOfNotNull(better, copy, published) }, files, settings, testJson, clock, Dispatchers.Default,
        ) { if (hasAllTimes) it.withAllTimes() else it }
    }
    private val published by lazy { PublishedGlobe(http, { server.url("/globe/") }, testJson, Dispatchers.Default) }

    /** Null in most tests: then there is only GitHub. */
    private var better: Better? = null

    /** The one that has exact copies of the files. */
    private var copy: Better? = null
    private var hasAllTimes = false

    /** What ECMWF knows. */
    private inner class Better(var json: String?, var problem: Exception? = null) : GlobeSource {
        var asked = 0
        override val knowsNewest get() = true
        override suspend fun newest(known: Instant?, now: Instant): FoundForecast? {
            answer()
            val forecast = parseGlobeManifest(testJson, json ?: throw HttpStatusException(404))
            return FoundForecast(forecast, json!!).takeIf { known == null || forecast.run > known }
        }

        override suspend fun picture(frame: GlobeFrame): ByteArray {
            answer()
            return if (frame.file in detailed || frame.file in more || json!!.contains(frame.file)) "direct ${frame.file}".toByteArray() else throw HttpStatusException(404)
        }

        /** The names of pictures that are not in the list. */
        val more = mutableSetOf<String>()

        /** The names of the pictures with more detail that are there. */
        val detailed = mutableSetOf<String>()
        override fun detailed(frame: GlobeFrame) = listOf("best_", "before_").map { frame.copy(file = it + frame.file) }

        private fun answer() {
            asked++
            problem?.let { throw it }
        }
    }

    /** The picture for now: 12 o'clock, the fifth one of the run of midnight. */
    private fun now(forecast: GlobeForecast): GlobeFrame =
        forecast.layers.getValue(GlobeLayer.Temperature).let { it.frames[it.indexAt(clock.instant(), GlobeLayer.Temperature)] }

    private suspend fun refresh() = globe.refresh(first = ::now)
    private fun put(manifest: String, vararg pictures: String) {
        answers["/globe/manifest.json"] = MockResponse(body = manifest)
        for (picture in pictures) answers["/globe/$picture"] = MockResponse(body = "picture of $picture")
    }

    @Before
    fun startWithTheFirstRun() = put(firstRun, "t2m_2026122300_012.png")

    @Test
    fun `the page and the download of all pictures never load the same one twice`() = test {
        refresh()
        val frame = globe.forecast.first()!!.layers.getValue(GlobeLayer.Temperature).frames.first()
        answers["/globe/${frame.file}"] = MockResponse.Builder().body("picture").headersDelay(300, TimeUnit.MILLISECONDS).build()
        val before = server.requestCount
        coroutineScope { List(3) { async { globe.load(frame) } }.awaitAll() }
        assertEquals(1, server.requestCount - before)
    }

    @Test
    fun `the list and the picture for the screen are loaded, and then nothing until there can be a new forecast`() = test {
        assertNull(globe.forecast.first())
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
        assertEquals(setOf("t2m_2026122300_012.png"), globe.saved.first())
        assertEquals(2, server.requestCount)

        // The next one is the one of 6 o'clock. It comes at 12:27.
        clock.time = Instant.parse("2026-12-23T12:19:00Z")
        assertEquals(RefreshResult.StillFresh, refresh())
        val file = globe.load(now(globe.forecast.first()!!).copy(file = "t2m_2026122300_012.png"))
        assertEquals("picture of t2m_2026122300_012.png", file.readText())
        assertEquals(2, server.requestCount)

        // It is late. Then the app asks every ten minutes.
        clock.time = Instant.parse("2026-12-23T12:27:00Z")
        assertEquals(RefreshResult.StillFresh, refresh())
        assertEquals(3, server.requestCount)
        put(nextRun, "t2m_2026122306_006.png", "t2m_2026122306_012.png")
        clock.time += Duration.ofMinutes(9)
        assertEquals(RefreshResult.StillFresh, refresh())
        assertEquals(3, server.requestCount)
        clock.time += Duration.ofMinutes(1)
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), globe.forecast.first()!!.run)
    }

    /** Otherwise the globe would lose its colours as soon as the new list is there. */
    @Test
    fun `the old forecast stays until the first picture of the new one is there`() = test {
        refresh()
        clock.time += Duration.ofHours(6)
        put(nextRun)
        assertEquals(RefreshResult.Failed(FailureReason.SourceError), refresh())
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
    }

    @Test
    fun `without a connection, and with an answer that is no list, the old forecast stays`() = test {
        refresh()
        clock.time += Duration.ofHours(6)
        put("<html>Not found</html>")
        assertEquals(RefreshResult.Failed(FailureReason.UnreadableAnswer), refresh())
        assertEquals(firstRun, database.globeManifest().get()!!.json)
        clock.time += Duration.ofMinutes(12)
        server.close()
        assertEquals(RefreshResult.Failed(FailureReason.Unreachable), refresh())
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
        assertTrue(globe.saved.first().isNotEmpty())
    }

    @Test
    fun `when nobody has an answer, opening the page again does not ask again at once, but the user can`() = test {
        val source = Better(null, HttpStatusException(503)).also { better = it }
        answers.remove("/globe/manifest.json")
        val problem = RefreshResult.Failed(FailureReason.SourceError)
        suspend fun open() = globe.refresh(isPatient = true, first = ::now)
        assertEquals(problem, open())
        assertEquals(1, source.asked)
        repeat(4) {
            clock.time += Duration.ofSeconds(12)
            assertEquals("the page still says it", problem, open())
        }
        assertEquals("also when the app was closed", problem, newGlobe().refresh(isPatient = true, first = ::now))
        assertEquals(1, source.asked)
        assertEquals("somebody taps on it", problem, refresh())
        assertEquals(2, source.asked)
        clock.time += Duration.ofSeconds(61)
        source.problem = null
        source.json = nextRun
        assertEquals(RefreshResult.Updated, open())
        source.problem = NoNetworkException()
        clock.time += Duration.ofHours(12)
        assertEquals(RefreshResult.Failed(FailureReason.NoConnection), open())
        source.problem = null
        assertEquals("without a network nobody was asked", RefreshResult.StillFresh, open())
    }

    /** That is what happens until the owner has published the first pictures. */
    @Test
    fun `when there are no pictures at the address, there is no forecast`() = test {
        answers.remove("/globe/manifest.json")
        assertEquals(RefreshResult.Failed(FailureReason.SourceError), refresh())
        assertNull(globe.forecast.first())
    }

    @Test
    fun `what an older version has saved in another format counts as nothing`() = test {
        refresh()
        val row = database.globeManifest().get()!!
        database.globeManifest().put(row.copy(json = row.json.replace("\"schema\": 1", "\"schema\": 0")))
        assertNull(globe.forecast.first())
        // It is new, but it cannot be used.
        clock.time += Duration.ofMinutes(2)
        assertEquals(RefreshResult.Updated, refresh())
    }

    @Test
    fun `with another address everything starts again`() = test {
        refresh()
        globe.deleteAll()
        assertNull(globe.forecast.first())
        assertEquals(emptySet<String>(), globe.saved.first())
    }

    @Test
    fun `the better source is asked first, and nobody else when it answers`() = test {
        better = Better(nextRun)
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        assertEquals(RefreshResult.Updated, refresh())
        val forecast = globe.forecast.first()!!
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), forecast.run)
        assertEquals("direct ${now(forecast).file}", globe.load(now(forecast)).readText())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `when the better source has a problem, the pictures come from GitHub, and it is asked last for some minutes`() = test {
        val source = Better(nextRun, HttpStatusException(503)).also { better = it }
        assertEquals(RefreshResult.Updated, refresh())
        val forecast = globe.forecast.first()!!
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), forecast.run)
        assertEquals("picture of t2m_2026122300_012.png", globe.load(now(forecast)).readText())
        assertEquals(1, source.asked)

        put(firstRun, "t2m_2026122300_000.png", "t2m_2026122300_003.png")
        val frames = forecast.layers.getValue(GlobeLayer.Temperature).frames
        globe.load(frames[0])
        assertEquals(1, source.asked)
        clock.time += Duration.ofMinutes(6)
        globe.load(frames[1])
        assertEquals(2, source.asked)
    }

    /** GitHub gets the new forecast some hours later. Until then only the better source has it. */
    @Test
    fun `a picture that GitHub does not have yet still comes from the better source after a problem`() = test {
        val source = Better(nextRun).also { better = it }
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        refresh()
        val frames = globe.forecast.first()!!.layers.getValue(GlobeLayer.Temperature).frames
        source.problem = HttpStatusException(503)
        // Not "not found", because that would mean that the forecast is too old.
        assertEquals(503, (runCatching { globe.load(frames[5]) }.exceptionOrNull() as HttpStatusException).status)
        source.problem = null
        assertEquals("direct ${frames[5].file}", globe.load(frames[5]).readText())
    }

    @Test
    fun `when the better source has a problem, an older forecast from GitHub does not count as the newest`() = test {
        val source = Better(nextRun).also { better = it }
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        refresh()
        source.problem = HttpStatusException(503)
        clock.time = Instant.parse("2026-12-23T19:40:00Z")
        assertEquals(RefreshResult.Failed(FailureReason.SourceError), refresh())
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), globe.forecast.first()!!.run)
    }

    /** Otherwise the globe would have no colours for the times that were not loaded before. */
    @Test
    fun `when nobody has the picture on the screen, an older forecast from GitHub is better than none`() = test {
        val source = Better(nextRun).also { better = it }
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        refresh()
        val newer = globe.forecast.first()!!
        val missing = now(newer)
        source.problem = HttpStatusException(503)
        // Another one that is missing changes nothing.
        assertEquals(false, globe.goBack(newer.layers.getValue(GlobeLayer.Temperature).frames[7], ::now))
        assertEquals(newer, globe.forecast.first())
        assertEquals(true, globe.goBack(missing, ::now))
        val older = globe.forecast.first()!!
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), older.run)
        assertEquals("picture of t2m_2026122300_012.png", globe.load(now(older)).readText())
        // There is nothing older than that.
        assertEquals(false, globe.goBack(now(older), ::now))

        // Some minutes later, everything is as it was.
        source.problem = null
        clock.time += Duration.ofMinutes(10)
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(newer, globe.forecast.first())
    }

    @Test
    fun `when GitHub has nothing newer, the better source is asked although it rests`() = test {
        val source = Better(firstRun).also { better = it }
        refresh()
        source.problem = HttpStatusException(503)
        clock.time = Instant.parse("2026-12-23T12:27:00Z")
        assertEquals(RefreshResult.Failed(FailureReason.SourceError), refresh())
        source.problem = null
        source.json = nextRun
        clock.time += Duration.ofMinutes(1)
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), globe.forecast.first()!!.run)
    }

    @Test
    fun `a picture with more detail comes from the source that has it, or from the forecast before`() = test {
        refresh()
        val frame = now(globe.forecast.first()!!)
        // GitHub has none.
        assertNull(globe.loadDetailed(frame, mayLoad = true))
        val source = Better(firstRun).also { better = it }
        assertNull("not there yet", globe.loadDetailed(frame, mayLoad = true))
        assertEquals(2, source.asked)

        source.detailed += "before_${frame.file}"
        assertNull("not without the wish of the user", globe.loadDetailed(frame, mayLoad = false))
        assertEquals(2, source.asked)
        assertEquals("direct before_${frame.file}", globe.loadDetailed(frame, mayLoad = true)!!.readText())
        // From now on it is on the phone, also without a connection, and also when nothing may be loaded.
        source.problem = IOException("no connection")
        assertEquals("before_${frame.file}", globe.loadDetailed(frame, mayLoad = true)!!.name)
        assertEquals("before_${frame.file}", globe.loadDetailed(frame, mayLoad = false)!!.name)

        source.problem = null
        source.detailed += "best_${frame.file}"
        assertEquals("best_${frame.file}", globe.loadDetailed(frame, mayLoad = true)!!.name)
    }

    @Test
    fun `without a connection only the first try for more detail is made`() = test {
        refresh()
        val frame = now(globe.forecast.first()!!)
        val source = Better(firstRun, IOException("no connection")).also { better = it }
        assertNull(globe.loadDetailed(frame, mayLoad = true))
        assertEquals(1, source.asked)
        source.problem = IllegalArgumentException("not a picture")
        assertNull(globe.loadDetailed(frame, mayLoad = true))
        assertEquals(2, source.asked)
    }

    @Test
    fun `an answer that cannot be read is a reason to ask GitHub, a missing network is not`() = test {
        val source = Better(nextRun, IllegalArgumentException("Another way of packing")).also { better = it }
        assertEquals(RefreshResult.Updated, refresh())
        source.problem = NoNetworkException()
        clock.time = Instant.parse("2026-12-23T19:40:00Z")
        val before = server.requestCount
        assertEquals(RefreshResult.Failed(FailureReason.NoConnection), refresh())
        assertEquals(before, server.requestCount)
    }

    private suspend fun picture(file: String) = globe.load(GlobeFrame(clock.instant(), file)).readText()

    @Test
    fun `when ECMWF has a problem, its copy is asked before GitHub, and what it says counts`() = test {
        val source = Better(nextRun, HttpStatusException(503)).also { better = it }
        val second = Better(nextRun).also { copy = it }
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(Instant.parse("2026-12-23T06:00:00Z"), globe.forecast.first()!!.run)
        assertEquals("direct t2m_2026122306_015.png", picture("t2m_2026122306_015.png"))
        assertEquals(1, source.asked)
        assertEquals(0, server.requestCount)

        // The copy has all forecasts, so nobody has a newer one. GitHub alone would not be believed.
        clock.time = Instant.parse("2026-12-23T19:40:00Z")
        assertEquals(RefreshResult.StillFresh, refresh())
        assertEquals(0, server.requestCount)

        // When both have a problem, GitHub is the last one.
        second.problem = IOException("no answer")
        put(nextRun, "t2m_2026122306_018.png")
        assertEquals("picture of t2m_2026122306_018.png", picture("t2m_2026122306_018.png"))
    }

    /** ECMWF keeps its files for four days. */
    @Test
    fun `a picture that is too old for ECMWF comes from its copy, and ECMWF is still the first one to ask`() = test {
        val source = Better(firstRun).also { better = it }
        val second = Better(firstRun).also { copy = it }
        second.more += "t2m_2026121800_000.png"
        assertEquals("direct t2m_2026121800_000.png", picture("t2m_2026121800_000.png"))
        assertEquals(1 to 1, source.asked to second.asked)
        assertEquals("direct t2m_2026122300_003.png", picture("t2m_2026122300_003.png"))
        assertEquals(2 to 1, source.asked to second.asked)
        // It is on the phone now.
        assertEquals("direct t2m_2026121800_000.png", picture("t2m_2026121800_000.png"))
        assertEquals(2 to 1, source.asked to second.asked)
    }

    @Test
    fun `a new forecast keeps the pictures of the past, and deletes what nobody can look at any more`() = test {
        hasAllTimes = true
        better = Better(firstRun)
        refresh()
        val frames = globe.forecast.first()!!.layers.getValue(GlobeLayer.Temperature).frames
        assertEquals(97, frames.size)
        for (file in listOf("t2m_2026122300_000.png", "t2m_2026122300_003.png", "t2m_2026122300_006.png")) picture(file)
        better!!.detailed += listOf("best_t2m_2026122300_003.png", "best_t2m_2026122300_009.png")
        for (index in listOf(49, 51)) assertNotNull(globe.loadDetailed(frames[index], mayLoad = true))

        val next = parseGlobeManifest(testJson, nextRun).run {
            copy(layers = layers.mapValues { (_, it) -> it.copy(frames = it.frames.mapIndexed { i, frame -> frame.copy(valid = run + Duration.ofHours(3L * i)) }) })
        }
        better!!.json = writeGlobeManifest(testJson, next)
        clock.time += Duration.ofHours(6)
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(
            setOf("t2m_2026122300_000.png", "t2m_2026122300_003.png", "best_t2m_2026122300_003.png", "t2m_2026122306_012.png"), globe.saved.first(),
        )
    }

    @Test
    fun `one source with a problem is no reason not to look for an older forecast at the next one`() = test {
        val source = Better(nextRun).also { better = it }
        copy = Better(nextRun)
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        refresh()
        val missing = now(globe.forecast.first()!!)
        source.problem = HttpStatusException(503)
        copy!!.problem = HttpStatusException(500)
        assertEquals(true, globe.goBack(missing, ::now))
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
    }
}
