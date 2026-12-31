package io.github.handsomevictor.weather.ui.globe

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.ecmwf.greyPng
import io.github.handsomevictor.weather.data.remote.globe.FoundForecast
import io.github.handsomevictor.weather.data.remote.globe.GlobeSource
import io.github.handsomevictor.weather.data.remote.globe.PublishedGlobe
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.GlobePictureFiles
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/** From a tap or a visit of the page to the requests, with a real database and a local web server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlobeViewModelTest : RepositoryTestBase() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val folder = File(context.cacheDir, UUID.randomUUID().toString())
    private val job = Job()
    private val scope = CoroutineScope(Dispatchers.Default + job)
    private lateinit var model: GlobeViewModel
    private lateinit var settings: Settings
    private lateinit var globeSettings: GlobeSettings
    private val tokyo = GeoPoint(35.66, 139.75)

    /** Null in most tests: then there is only GitHub. */
    private var better: GlobeSource? = null

    @Before
    fun openPage() {
        // The test itself waits on the main thread.
        Dispatchers.setMain(Dispatchers.Default)
        answers["/globe/manifest.json"] = MockResponse(body = fixture("globe/manifest.json"))
        val files = GlobePictureFiles(folder.resolve("globe"), limit = 1_000_000, clock, Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.resolve("settings.preferences_pb") }
        settings = Settings(store)
        globeSettings = GlobeSettings(store)
        val globe = GlobeRepository(database.globeManifest(), { listOfNotNull(better, PublishedGlobe(http, { server.url("/globe/") }, testJson, Dispatchers.Default)) }, files, globeSettings, testJson, clock, Dispatchers.Default)
        name = PlaceName("Tokyo", "Tokyo", "Japan", "JP")
        model = GlobeViewModel(
            context, globe, weather, forecasts, clock, places, newRefresher(context), globeSettings, settings, Cities { context.assets.open("cities.tsv") }, scope,
        )
    }

    @After
    fun closePage() = test {
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        job.cancelAndJoin()
        folder.deleteRecursively()
        Dispatchers.resetMain()
    }

    private suspend fun <T> Flow<T>.until(isThere: (T) -> Boolean): T = withTimeout(20_000) { first(isThere) }

    private fun requests() = generateSequence { server.takeRequest(0, TimeUnit.SECONDS) }.map { it.url.encodedPath }.toList()

    @Test
    fun `one tap is one request`() = test {
        model.choose(GlobeTarget(tokyo))
        val point = model.point.until { it?.weather != null && it.name is PointName.Known }!!
        assertEquals(PointName.Known("Tokyo", "Japan"), point.name)
        assertNull(point.problem)
        assertEquals(listOf("/v1/forecast"), requests())
        val temperature = point.weather!!.temperature
        settings.setTemperatureUnit(TemperatureUnit.Fahrenheit)
        model.point.until { it?.weather != null && it.weather.temperature != temperature }
        // It is known for an hour.
        model.choose(GlobeTarget(tokyo))
        model.point.until { it?.weather != null }
        assertEquals(emptyList<String>(), requests())
        model.close()
        model.point.until { it == null }
    }

    private suspend fun choose(place: GeoPoint) {
        model.choose(GlobeTarget(place))
        model.point.until { it?.weather != null && it.name != PointName.Searching }
    }

    @Test
    fun `a place can be saved, and the sheet says so`() = test {
        language = Locale.CHINESE
        choose(tokyo)
        assertEquals(Saving.Possible, model.point.until { it?.saving != null }!!.saving)
        requests()
        // A second tap on the button is no second place.
        model.add()
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        // The phone has said "Tokyo". The name in the language of the app follows at once.
        val place = places.all.until { all -> all.any { it.name == "东京" } }.single()
        assertEquals("JP", place.countryCode)
        assertEquals("the zone of its forecast", "Europe/Paris", place.timezone)
        assertEquals(GridPoint.of(35.66, 139.75), place.point)
        assertEquals("its weather is there already", emptyList<String>(), requests())
        // It is on the globe, and nobody can add it again.
        assertEquals("东京", model.state.until { it?.places?.size == 1 }!!.places.single().name)
        model.choose(GlobeTarget(GeoPoint(tokyo.latitude + 0.002, tokyo.longitude)))
        model.point.until { it?.saving == Saving.Saved }
        // Unless it is deleted.
        places.remove(place.id)
        model.point.until { it?.saving == Saving.Possible }
    }

    @Test
    fun `in another language, the name in the sheet is another one`() = test {
        model.onLanguage(Locale.ENGLISH)
        choose(tokyo)
        language = Locale.CHINESE
        name = PlaceName("东京", null, "日本", "JP")
        model.onLanguage(Locale.CHINESE)
        model.point.until { it?.name == PointName.Known("东京", "日本") }

        language = Locale.ENGLISH
        val position = GridPoint.of(48.8534, 2.3488)
        places.add(FoundPlace("Paris", null, null, "FR", "Europe/Paris", position, geonamesId = 2_988_507, language = "en"))
        val paris = model.state.until { it?.places?.size == 1 }!!.places.single()
        model.onLanguage(Locale.ENGLISH)
        model.choose(GlobeTarget(paris.point, saved = paris))
        model.point.until { it?.name == PointName.Known("Paris", null) }
        language = Locale.CHINESE
        model.onLanguage(Locale.CHINESE)
        model.point.until { it?.name == PointName.Known("巴黎", null) }
    }

    /** The phone calls the middle of Cairo "Al Qebleyah". */
    @Test
    fun `a city of the globe has the name that is written there, also when it is saved`() = test {
        name = PlaceName("Al Qebleyah", "Cairo Governorate", "Egypt", "EG")
        model.onLanguage(Locale.ENGLISH)
        val cairo = model.cities.until { it.isNotEmpty() }.first { it.city.english == "Cairo" }
        model.choose(GlobeTarget(cairo.point, city = cairo))
        model.point.until { it?.weather != null && it.name == PointName.Known("Cairo", "Egypt") }
        model.onLanguage(Locale.CHINESE)
        model.point.until { it?.name == PointName.Known("开罗", "埃及") }
        language = Locale.CHINESE
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        val saved = places.all.until { it.isNotEmpty() }.single()
        assertEquals(listOf("开罗", "EG"), listOf(saved.name, saved.countryCode))
        // Its number at GeoNames, so that it also has a name in the other language.
        language = Locale.ENGLISH
        places.translateNames()
        assertEquals("Cairo", places.all.first().single().name)
    }

    /** Without a connection, the page must not wait for an attempt that cannot succeed. */
    @Test
    fun `the page knows when there is no connection`() = test {
        val manager = shadowOf(context.getSystemService(ConnectivityManager::class.java))
        manager.setDefaultNetworkActive(false)
        assertTrue(model.pictures.until { it.saved != null }.isOffline)
        manager.setDefaultNetworkActive(true)
    }

    /** The middle of its grid point lies in another department. */
    @Test
    fun `a place in France has the alerts of the point that was chosen`() = test {
        name = PlaceName("Tain-l'Hermitage", "Auvergne-Rhône-Alpes", "France", "FR")
        choose(GeoPoint(45.0705, 4.8345))
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        assertEquals("26", database.savedPlaces().all().single().exactZones)
    }

    @Test
    fun `without a service for names, a place is called by the town in the area`() = test {
        name = null
        choose(tokyo)
        assertEquals(PointName.Known("Near Tokyo", country = null), model.point.value!!.name)
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        assertEquals("Near Tokyo", places.all.first().single().name)
        name = PlaceName("Minato", "Tokyo", "Japan", "JP")
        places.translateNames()
        assertEquals("the phone knows it now", "Minato", places.all.first().single().name)
    }

    @Test
    fun `in the middle of an ocean, a place is called by its position`() = test {
        name = null
        choose(GeoPoint(-48.88, -123.39))
        assertEquals(PointName.Unknown, model.point.value!!.name)
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        assertEquals("48.88° S, 123.39° W", places.all.first().single().name)
    }

    @Test
    fun `when there are too many places, the sheet says so for this one`() = test {
        repeat(PlaceRepository.MOST_PLACES) {
            places.add(FoundPlace("Place $it", null, null, null, "UTC", GridPoint.of(it.toDouble(), 10.0)))
        }
        choose(tokyo)
        model.add()
        model.point.until { it?.saving == Saving.TooMany }
        choose(GeoPoint(-33.87, 151.21))
        model.point.until { it?.saving == Saving.Possible }
    }

    @Test
    fun `when the weather of a point cannot be loaded, the sheet says so and tries again`() = test {
        val answer = answers.remove("/v1/forecast")!!
        model.choose(GlobeTarget(tokyo))
        val point = model.point.until { it?.problem != null }!!
        assertEquals(FailureReason.SourceError, point.problem)
        assertNull(point.weather)
        answers["/v1/forecast"] = answer
        clock.time += Duration.ofMinutes(2)
        model.askForWeather()
        assertNull(model.point.until { it?.weather != null }!!.problem)
    }

    @Test
    fun `without pictures at the address there is a reason and no forecast`() = test {
        answers.remove("/globe/manifest.json")
        model.refresh()
        val state = model.state.until { it?.problem != null }!!
        assertEquals(FailureReason.SourceError, state.problem)
        assertNull(state.forecast)
    }

    @Test
    fun `the lines come from the app, and the borders until the user does not want them`() = test {
        assertNotNull(model.lines.until { it != null }!!.borders)
        globeSettings.setShowsBorders(false)
        assertNull(model.lines.until { it != null && it.borders == null }!!.borders)
    }

    /** ECMWF with one grey picture for all times, and which files it was asked for. */
    private inner class Pictures : GlobeSource {
        val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
        @Volatile var isSlow = false
        override suspend fun newest(known: Instant?, now: Instant) =
            fixture("globe/manifest.json").let { FoundForecast(parseGlobeManifest(testJson, it), it) }.takeIf { known == null }
        override suspend fun picture(frame: GlobeFrame): ByteArray {
            asked += frame.file
            if (isSlow) delay(100)
            return if (frame.file.startsWith("detailed_")) greyPng(ByteArray(3600 * 1800) { 99 }, 3600, 1800) else greyPng(ByteArray(1440 * 720) { 120 }, 1440, 720)
        }
        override fun detailed(frame: GlobeFrame) = listOf(frame.copy(file = "detailed_${frame.file}"))
        fun detailed() = synchronized(asked) { asked.filter { it.startsWith("detailed_") } }
    }

    @Test
    fun `a globe that is zoomed in gets more detail for the picture on the screen, and only for that one`() = test {
        val source = Pictures().also { better = it }
        val pictures = scope.launch { model.pictures.collect {} }
        model.refresh()
        val file = "t2m_2026122300_012.png"
        model.pictures.until { file in it.opened }
        delay(500)
        assertEquals("not for the whole globe", emptyList<String>(), source.detailed())

        val close = GlobeLook(GlobeLayer.Temperature, time = null, isClose = true)
        model.onLook(close)
        val detailed = model.pictures.until { it.detailed != null }.detailed!!
        assertEquals(file, detailed.file)
        assertEquals(99 / 255.0, detailed.picture.shareAt(tokyo), 0.001)
        assertEquals(listOf("detailed_$file"), source.detailed())

        // While the time runs, no picture is on the screen for long.
        val next = Instant.parse("2026-12-23T18:00:00Z")
        model.onLook(close.copy(time = next, isPlaying = true))
        delay(700)
        assertEquals(1, source.detailed().size)
        model.onLook(close.copy(time = next))
        model.pictures.until { it.detailed?.file == "t2m_2026122300_018.png" }
        // It is on the phone already.
        model.onLook(close)
        model.pictures.until { it.detailed?.file == file }
        assertEquals(2, source.detailed().size)
        pictures.cancel()
    }

    @Test
    fun `without automatic updates, more detail is not loaded either`() = test {
        val source = Pictures().also { better = it }
        globeSettings.setUpdatesItself(false)
        val pictures = scope.launch { model.pictures.collect {} }
        model.onLook(GlobeLook(GlobeLayer.Temperature, time = null, isClose = true))
        delay(700)
        assertEquals(emptyList<String>(), source.asked.toList())
        // The user has asked for this forecast.
        model.retry()
        model.pictures.until { it.detailed != null }
        pictures.cancel()
    }

    @Test
    fun `a phone with very little memory does not get more detail`() = test {
        shadowOf(context.getSystemService(ActivityManager::class.java)).setIsLowRamDevice(true)
        val source = Pictures().also { better = it }
        val pictures = scope.launch { model.pictures.collect {} }
        model.refresh()
        model.onLook(GlobeLook(GlobeLayer.Temperature, time = null, isClose = true))
        model.pictures.until { "t2m_2026122300_012.png" in it.opened }
        delay(700)
        assertEquals(emptyList<String>(), source.detailed())
        pictures.cancel()
    }

    private suspend fun allFiles() = globeFiles(model.state.until { it?.forecast != null }!!.forecast!!)
    private fun globeFiles(forecast: GlobeForecast) = forecast.layers.values.flatMap { layer -> layer.frames.map { it.file } }.toSet()

    @Test
    fun `one tap loads all days, and nothing twice`() = test {
        val source = Pictures().also { better = it }
        val collecting = scope.launch { model.download.collect {} }
        model.refresh()
        val all = allFiles()
        assertEquals(GlobeDownload.Phase.Possible, model.download.until { it != null }!!.phase)
        model.downloadAll()
        val done = model.download.until { it?.phase == GlobeDownload.Phase.Done }!!
        assertEquals(all.size to 0, done.total to done.missing)
        assertEquals(all.sorted(), synchronized(source.asked) { source.asked.sorted() })
        // Everything is there, so another tap has nothing to do.
        model.downloadAll()
        delay(300)
        assertEquals(all.size, source.asked.size)
        collecting.cancel()
    }

    @Test
    fun `the download can be stopped, and goes on later`() = test {
        val source = Pictures().also { better = it }
        source.isSlow = true
        val collecting = scope.launch { model.download.collect {} }
        model.refresh()
        val all = allFiles()
        model.downloadAll()
        model.download.until { it?.phase == GlobeDownload.Phase.Running && it.missing < it.total - 5 }
        model.stopDownload()
        model.download.until { it?.phase == GlobeDownload.Phase.Possible }
        val asked = source.asked.size
        delay(400)
        assertEquals(asked, source.asked.size)
        source.isSlow = false
        model.downloadAll()
        model.download.until { it?.phase == GlobeDownload.Phase.Done }
        // Only the four that were stopped are asked for again.
        assertTrue("${source.asked.size} of ${all.size}", source.asked.size <= all.size + 4)
        collecting.cancel()
    }

    @Test
    fun `with the switch in the settings, the page loads all days on its own, until the user stops it`() = test {
        val source = Pictures().also { better = it }
        source.isSlow = true
        globeSettings.setLoadsAll(true)
        val collecting = scope.launch { model.download.collect {} }
        model.refresh()
        model.download.until { it?.phase == GlobeDownload.Phase.Running }
        model.stopDownload()
        model.download.until { it?.phase == GlobeDownload.Phase.Possible }
        source.isSlow = false
        delay(300)
        assertEquals(GlobeDownload.Phase.Possible, model.download.value!!.phase)
        model.downloadAll()
        model.download.until { it?.phase == GlobeDownload.Phase.Done }
        collecting.cancel()
    }

    @Test
    fun `without automatic updates, the switch waits until the user has asked for this forecast`() = test {
        val source = Pictures().also { better = it }
        globeSettings.setLoadsAll(true)
        globeSettings.setUpdatesItself(false)
        val collecting = scope.launch { model.download.collect {} }
        model.refresh()
        delay(500)
        assertEquals(0, source.asked.size)
        model.retry()
        model.download.until { it?.phase == GlobeDownload.Phase.Done }
        collecting.cancel()
    }

    @Test
    fun `when the pictures do not come, the page says how many are missing`() = test {
        better = object : GlobeSource {
            private val good = Pictures()
            override suspend fun newest(known: Instant?, now: Instant) = good.newest(known, now)
            override suspend fun picture(frame: GlobeFrame) = if (frame.file.startsWith("precip")) throw HttpStatusException(503) else good.picture(frame)
        }
        val collecting = scope.launch { model.download.collect {} }
        model.refresh()
        val rain = allFiles().count { it.startsWith("precip") }
        model.downloadAll()
        assertEquals(rain, model.download.until { it?.phase == GlobeDownload.Phase.Incomplete }!!.missing)
        collecting.cancel()
    }

    @Test
    fun `the cities of the world are there`() = test {
        assertEquals(12, model.cities.until { it.isNotEmpty() }.size)
    }

    /** The list came from ECMWF, and then its pictures did not. GitHub has only the forecast before that one. */
    @Test
    fun `without its pictures, the page goes back to the older forecast of GitHub`() = test {
        val newer = fixture("globe/manifest.json").replace("2026-12-23T00:00:00Z", "2026-12-23T06:00:00Z").replace("2026122300", "2026122306")
        better = object : GlobeSource {
            override suspend fun newest(known: Instant?, now: Instant) = FoundForecast(parseGlobeManifest(testJson, newer), newer).takeIf { known == null }
            private var isFirst = true
            override suspend fun picture(frame: GlobeFrame) = if (isFirst) "no picture".toByteArray().also { isFirst = false } else throw HttpStatusException(503)
        }
        answers["/globe/t2m_2026122300_012.png"] = MockResponse(body = "the same time")
        clock.time = Instant.parse("2026-12-23T13:00:00Z")
        val collecting = scope.launch { model.state.collect {} }
        model.refresh()
        assertEquals("2026-12-23T06:00:00Z", model.state.until { it?.forecast != null }!!.forecast!!.run.toString())
        val showing = scope.launch { model.pictures.collect {} }
        model.state.until { it?.forecast?.run == Instant.parse("2026-12-23T00:00:00Z") }
        showing.cancel()
        collecting.cancel()
    }

    /** The picture on the screen is loaded before the new list is used, and it is the one that the user looks at. */
    @Test
    fun `the page loads the list and the picture for now`() = test {
        val picture = "/globe/t2m_2026122300_012.png"
        answers[picture] = MockResponse(body = "no picture, but that comes later")
        val collecting = scope.launch { model.state.collect {} }
        model.refresh()
        assertEquals("2026-12-23T00:00:00Z", model.state.until { it?.forecast != null }!!.forecast!!.run.toString())
        assertEquals(listOf("/globe/manifest.json", picture), requests())
        collecting.cancel()
    }

    @Test
    fun `when the automatic updates are off, nothing is loaded until the user asks for it`() = test {
        val picture = "/globe/t2m_2026122300_012.png"
        answers[picture] = MockResponse(body = "no picture, but that does not matter here")
        globeSettings.setUpdatesItself(false)
        val collecting = scope.launch { model.state.collect {} }
        val showing = scope.launch { model.pictures.collect {} }
        model.refresh()
        assertEquals(GlobeUpdate.Possible, model.state.until { it != null }!!.update)
        assertFalse(model.pictures.until { it.saved != null }.mayLoad)
        delay(300)
        assertEquals(emptyList<String>(), requests())

        model.retry()
        val state = model.state.until { it?.forecast != null && it.update == GlobeUpdate.Possible }!!
        assertNull(state.problem)
        assertTrue(model.pictures.until { it.mayLoad }.mayLoad)
        assertEquals(listOf("/globe/manifest.json", picture), requests().take(2))
        model.retry()
        model.state.until { it?.update == GlobeUpdate.Newest }
        model.refresh()
        model.state.until { it?.update == GlobeUpdate.Possible }

        globeSettings.setUpdatesItself(true)
        assertNull(model.state.until { it?.update == null }!!.update)
        showing.cancel()
        collecting.cancel()
    }

    /** The user has asked for the last forecast, not for the next one. */
    @Test
    fun `when the automatic updates are off, a saved forecast stays`() = test {
        answers["/globe/t2m_2026122300_012.png"] = MockResponse(body = "no picture, but that does not matter here")
        val collecting = scope.launch { model.state.collect {} }
        model.refresh()
        model.state.until { it?.forecast != null }
        globeSettings.setUpdatesItself(false)
        requests()
        clock.time += Duration.ofDays(2)
        model.refresh()
        assertEquals("2026-12-23T00:00:00Z", model.state.until { it?.update == GlobeUpdate.Possible }!!.forecast!!.run.toString())
        delay(300)
        assertEquals(emptyList<String>(), requests())
        collecting.cancel()
    }
}
