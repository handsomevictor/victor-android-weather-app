package io.github.handsomevictor.weather.data.repo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class GlobeRepositoryTest : RepositoryTestBase() {
    private val firstRun = fixture("globe/manifest.json")
    /** The times of its pictures are the same, only the names are new. */
    private val nextRun = firstRun.replace("2026-12-23T00:00:00Z", "2026-12-23T06:00:00Z").replace("2026122300", "2026122306")
    private val globe by lazy {
        val folder = ApplicationProvider.getApplicationContext<Context>().cacheDir.resolve("globe")
        val files = GlobePictureFiles(folder, limit = 1_000, clock, Dispatchers.IO)
        GlobeRepository(database.globeManifest(), http, { server.url("/globe/") }, files, testJson, clock, Dispatchers.Default)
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
    fun `the list and the picture for the screen are loaded, and then nothing for six hours`() = test {
        assertNull(globe.forecast.first())
        assertEquals(RefreshResult.Updated, refresh())
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
        assertEquals(setOf("t2m_2026122300_012.png"), globe.saved())
        assertEquals(2, server.requestCount)

        clock.time += Duration.ofMinutes(359)
        assertEquals(RefreshResult.StillFresh, refresh())
        val file = globe.load(now(globe.forecast.first()!!).copy(file = "t2m_2026122300_012.png"))
        assertEquals("picture of t2m_2026122300_012.png", file.readText())
        assertEquals(2, server.requestCount)

        put(nextRun, "t2m_2026122306_018.png")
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
        clock.time += Duration.ofMinutes(2)
        server.close()
        assertEquals(RefreshResult.Failed(FailureReason.Unreachable), refresh())
        assertEquals(Instant.parse("2026-12-23T00:00:00Z"), globe.forecast.first()!!.run)
        assertTrue(globe.saved().isNotEmpty())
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
        assertEquals(emptySet<String>(), globe.saved())
    }
}
