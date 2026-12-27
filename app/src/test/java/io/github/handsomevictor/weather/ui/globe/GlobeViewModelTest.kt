package io.github.handsomevictor.weather.ui.globe

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.GlobePictureFiles
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.testJson
import java.io.File
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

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
    private val tokyo = GeoPoint(35.66, 139.75)

    @Before
    fun openPage() {
        // The test itself waits on the main thread.
        Dispatchers.setMain(Dispatchers.Default)
        answers["/globe/manifest.json"] = MockResponse(body = fixture("globe/manifest.json"))
        val files = GlobePictureFiles(folder.resolve("globe"), limit = 1_000_000, clock, Dispatchers.IO)
        val globe = GlobeRepository(database.globeManifest(), http, { server.url("/globe/") }, files, testJson, clock, Dispatchers.Default)
        val store = PreferenceDataStoreFactory.create(scope = scope) { folder.resolve("settings.preferences_pb") }
        settings = Settings(store)
        name = PlaceName("Tokyo", "Tokyo", "Japan", "JP")
        model = GlobeViewModel(
            context, globe, weather, forecasts, { name }, clock, places, newRefresher(context), GlobeSettings(store), settings, scope,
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
        model.choose(tokyo, saved = null)
        val point = model.point.until { it?.weather != null && it.name is PointName.Known }!!
        assertEquals(PointName.Known("Tokyo", "Japan"), point.name)
        assertNull(point.problem)
        assertEquals(listOf("/v1/forecast"), requests())
        val temperature = point.weather!!.temperature
        settings.setTemperatureUnit(TemperatureUnit.Fahrenheit)
        model.point.until { it?.weather != null && it.weather.temperature != temperature }
        // It is known for an hour.
        model.choose(tokyo, saved = null)
        model.point.until { it?.weather != null }
        assertEquals(emptyList<String>(), requests())
        model.close()
        model.point.until { it == null }
    }

    private suspend fun choose(place: GeoPoint) {
        model.choose(place, saved = null)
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
        model.choose(GeoPoint(tokyo.latitude + 0.002, tokyo.longitude), saved = null)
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
        model.choose(paris.point, paris)
        model.point.until { it?.name == PointName.Known("Paris", null) }
        language = Locale.CHINESE
        model.onLanguage(Locale.CHINESE)
        model.point.until { it?.name == PointName.Known("巴黎", null) }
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
    fun `without a service for names, a place is called by its position`() = test {
        name = null
        choose(tokyo)
        assertEquals(PointName.Unknown, model.point.value!!.name)
        model.add()
        model.point.until { it?.saving == Saving.Saved }
        assertEquals("35.66° N, 139.75° E", places.all.first().single().name)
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
        model.choose(tokyo, saved = null)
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
    fun `the lines come from the app, and the borders only when the user wants them`() = test {
        assertNull(model.lines.until { it != null }!!.borders)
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
}
