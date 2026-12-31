package io.github.handsomevictor.weather.ui.globe

import android.graphics.Bitmap
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.globe.GlobeDemand
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class GlobeLoaderTest {
    private val run = Instant.parse("2026-12-23T12:00:00Z")

    private fun forecast(name: String = "", frames: Int = 5) = GlobeForecast(
        run, run, "ECMWF",
        GlobeLayer.entries.associateWith { layer ->
            GlobePictures(
                GlobeScale(0.0, 1.0, false),
                List(frames) { GlobeFrame(run + Duration.ofHours(3L * it), "$name${layer.name.first().lowercase()}$it") },
            )
        },
    )

    private fun picture() = GlobePicture(Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8))

    private val requests = mutableListOf<String>()
    private val discarded = mutableListOf<String>()
    private val noPicture = mutableSetOf<String>()
    private var outdated = 0
    private val onPhone = MutableStateFlow(emptySet<String>())

    /** What the source does. */
    private var answer: suspend (String) -> Unit = {}
    private val demand = MutableStateFlow<GlobeDemand?>(null)

    private val loader = GlobeLoader(
        saved = onPhone,
        load = { requests += it.file; answer(it.file); File(it.file) },
        discard = { discarded += it.file },
        computation = Dispatchers.Unconfined,
        onOutdated = { outdated++ },
        decode = { if (it.name in noPicture) throw IOException("no picture") else picture() },
    )

    private fun loading(block: suspend TestScope.(Job) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val job = launch { loader.run(demand) }
        block(job)
        job.cancel()
    }

    private val opened get() = loader.pictures.value.opened.keys

    @Test
    fun `the picture on the screen comes first, then the rest of the layer, then the other layer`() = loading {
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2)
        assertEquals(listOf("t2", "t3", "t4", "t1", "t0", "p0", "p1", "p2", "p3", "p4"), requests)
        // The other layer is on the phone, but it does not use the memory.
        assertEquals(setOf("t0", "t1", "t2", "t3", "t4"), opened)
        assertTrue("p4" in loader.pictures.value.saved!!)

        demand.value = GlobeDemand(forecast(), GlobeLayer.Precipitation, index = 1)
        assertEquals(setOf("p0", "p1", "p2", "p3", "p4"), opened)
    }

    @Test
    fun `mobile data is only used for what the user looks at`() = loading {
        onPhone.value = setOf("t4")
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2, isMetered = true)
        // The last one is on the phone and needs no data.
        assertEquals(listOf("t2", "t4"), requests)
        demand.value = demand.value!!.copy(index = 0)
        assertEquals(listOf("t2", "t4", "t0"), requests)
        demand.value = demand.value!!.copy(isPlaying = true)
        assertEquals(listOf("t2", "t4", "t0", "t1"), requests)
    }

    @Test
    fun `a picture that the download of all days has brought is on the phone`() = loading {
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2, isMetered = true)
        onPhone.value = setOf("t2", "p1")
        assertEquals(setOf("t2", "p1"), loader.pictures.value.saved)
    }

    @Test
    fun `it leaves a picture that nobody waits for any more`() = loading {
        val slow = CompletableDeferred<Unit>()
        answer = { if (it == "t2") slow.await() }
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2, isMetered = true)
        assertEquals(emptySet<String>(), opened)
        demand.value = demand.value!!.copy(index = 0)
        assertEquals(setOf("t0"), opened)
        slow.complete(Unit)
        assertEquals(setOf("t0"), opened)
    }

    @Test
    fun `without a connection it asks once and waits for another chance`() = loading {
        answer = { throw IOException("no connection") }
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2)
        assertEquals(listOf("t2"), requests)
        assertEquals(mapOf("t2" to FailureReason.Unreachable), loader.pictures.value.failed)
        // The user wants to see another one.
        demand.value = demand.value!!.copy(index = 0)
        assertEquals(listOf("t2", "t0"), requests)

        answer = {}
        loader.retry()
        assertEquals(emptyMap<String, FailureReason>(), loader.pictures.value.failed)
        assertEquals(setOf("t0", "t1", "t2", "t3", "t4"), opened)
        val before = loader.pictures.value
        loader.retry()
        assertEquals("nothing to repeat", before, loader.pictures.value)
    }

    @Test
    fun `when it fails again after another chance, it says so again`() = loading {
        answer = { throw IOException("no connection") }
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2)
        loader.retry()
        assertEquals(listOf("t2", "t2"), requests)
        assertEquals(setOf("t2"), loader.pictures.value.failed.keys)
    }

    /** The source keeps the pictures of one run. Later they are gone, and the list on the phone is too old. */
    @Test
    fun `a picture that is gone means that there is a newer forecast`() = loading {
        answer = { if (it.startsWith("new")) Unit else throw HttpStatusException(404) }
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2)
        assertEquals(1, outdated)
        demand.value = GlobeDemand(forecast("new "), GlobeLayer.Temperature, index = 1, isMetered = true)
        assertEquals(setOf("new t1"), opened)
        assertEquals(1, outdated)
    }

    @Test
    fun `a file that is no picture is deleted and not shown`() = loading {
        noPicture += "t2"
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2, isMetered = true)
        assertEquals(listOf("t2"), discarded)
        assertEquals(mapOf("t2" to FailureReason.UnreadableAnswer), loader.pictures.value.failed)
        assertFalse("t2" in loader.pictures.value.saved!!)
    }

    /** Otherwise the globe would be grey for a moment. */
    @Test
    fun `the old pictures stay until the new one is there`() = loading {
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2, isMetered = true)
        val slow = CompletableDeferred<Unit>()
        answer = { slow.await() }
        demand.value = GlobeDemand(forecast("new "), GlobeLayer.Temperature, index = 1, isMetered = true)
        assertEquals(setOf("t2"), opened)
        slow.complete(Unit)
        assertEquals(setOf("new t1"), opened)
    }

    @Test
    fun `it gives the memory back when the page is gone`() = loading { job ->
        demand.value = GlobeDemand(forecast(), GlobeLayer.Temperature, index = 2)
        assertEquals(5, opened.size)
        job.cancel()
        assertEquals(LoadedPictures(), loader.pictures.value)
    }

    @Test
    fun `between two pictures both are drawn`() {
        val pictures = forecast().layers.getValue(GlobeLayer.Temperature)
        val (first, second) = List(2) { picture() }
        val both = mapOf("t1" to first, "t2" to second)
        fun at(hours: Double, opened: Map<String, GlobePicture> = both) = pictures.valuesAt(run.epochSecond + hours * 3600, opened)

        assertEquals(listOf(first, 1f, null, 0f), at(3.0)!!.run { listOf(before, beforeShare, after, afterShare) })
        val between = at(4.0)!!
        assertEquals(first to second, between.before to between.after)
        assertEquals(0.667f, between.beforeShare, 0.001f)
        assertEquals(0.333f, between.afterShare, 0.001f)
        // One of them is not there: the other one fades.
        assertEquals(0.667f, at(4.0, both - "t2")!!.beforeShare, 0.001f)
        assertEquals(second to 0.333f, at(4.0, both - "t1")!!.let { it.before to (it.beforeShare * 1000).toInt() / 1000f })
        assertNull(at(9.0))
        assertNull(at(99.0))
    }

    @Test
    fun `more detail takes the place of its own picture, and goes when the time moves on`() {
        val pictures = forecast().layers.getValue(GlobeLayer.Temperature)
        val (first, second, detailed) = List(3) { picture() }
        val both = mapOf("t1" to first, "t2" to second)
        fun shares(hours: Double, file: String, share: Float) =
            pictures.valuesAt(run.epochSecond + hours * 3600, both, ShownDetail(DetailedPicture(file, detailed), share))!!
                .run { listOf(beforeShare, afterShare, detailedShare).map { (it * 1000).toInt() } }
        assertEquals(listOf(0, 0, 1000), shares(3.0, "t1", 1f))
        assertEquals("it comes softly", listOf(750, 0, 250), shares(3.0, "t1", 0.25f))
        assertEquals(listOf(0, 333, 666), shares(4.0, "t1", 1f))
        assertEquals("the one after it", listOf(666, 0, 333), shares(4.0, "t2", 1f))
        assertEquals("of another time", listOf(1000, 0, 0), shares(3.0, "t7", 1f))
        assertEquals(0, shares(6.0, "t1", 1f).last())
    }

    /** Six days before the forecast and six days of it are 97 pictures of 1 MB. */
    @Test
    fun `however far the slider goes, there are few pictures in the memory`() {
        val long = forecast(frames = 97)
        onPhone.value = List(97) { "t$it" }.toSet() - "t60"
        loading {
            for (index in listOf(48, 90, 3, 30)) {
                demand.value = GlobeDemand(long, GlobeLayer.Temperature, index, isMetered = true)
                assertEquals((maxOf(0, index - 8)..minOf(96, index + 8)).map { "t$it" }.toSet() - "t60", opened)
            }
            // Also when the finger is on a picture that is not on the phone.
            demand.value = GlobeDemand(long, GlobeLayer.Temperature, 60, isMetered = true, isMoving = true)
            assertEquals((52..68).map { "t$it" }.toSet() - "t60", opened)
            assertEquals(emptyList<String>(), requests.filter { it == "t60" })
        }
    }

    @Test
    fun `when the picture for now cannot come, the nearest one on the phone takes its place`() {
        val frames = forecast(frames = 9).layers.getValue(GlobeLayer.Temperature).frames
        fun best(pictures: LoadedPictures) = pictures.bestFor(4, frames)
        val saved = setOf("t1", "t6", "t8")
        assertEquals("it can still come", 4, best(LoadedPictures(saved = saved)))
        assertEquals("nobody knows yet what is on the phone", 4, best(LoadedPictures(isOffline = true)))
        assertEquals(6, best(LoadedPictures(saved = saved, isOffline = true)))
        assertEquals(6, best(LoadedPictures(saved = saved, failed = mapOf("t4" to FailureReason.SourceError))))
        assertEquals(6, best(LoadedPictures(saved = saved, mayLoad = false)))
        assertEquals("it is there", 4, best(LoadedPictures(saved = saved + "t4", isOffline = true)))
        assertEquals("there is none at all", 4, best(LoadedPictures(saved = emptySet(), isOffline = true)))
    }
}
