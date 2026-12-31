package io.github.handsomevictor.weather.data.repo

import android.content.Context
import android.net.ConnectivityManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.hasNetwork
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.Towns
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.di.simplified
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.guard.end
import io.github.handsomevictor.weather.location.LocationSource
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.location.Position
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.widget.Widgets
import io.github.handsomevictor.weather.work.WidgetRefresher
import io.github.handsomevictor.weather.work.WidgetSchedule
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** The repositories with a real database and a local web server. */
abstract class RepositoryTestBase {
    protected class TestClock(var time: Instant) : Clock() {
        override fun instant() = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    protected val eiffelTower = GridPoint.of(48.8584, 2.2945)
    protected val clock = TestClock(Instant.parse("2026-12-23T12:05:00Z"))
    protected val server = MockWebServer()
    protected val answers = mutableMapOf<String, MockResponse>()

    /** For answers that depend on more than the path. */
    protected var special: (RecordedRequest) -> MockResponse? = { null }
    protected var key: String? = null
    protected var position: Position? = Position(eiffelTower, uncertaintyKm = 2.0)

    /** Whether the app may know the position. */
    protected var mayLocate = true

    private val locations = object : LocationSource {
        override suspend fun locate(background: Boolean) = locating().let { position }
        override fun isAllowed() = mayLocate
    }

    /** What the phone calls this position. */
    protected var name: PlaceName? = PlaceName("Paris", "Île-de-France", "France", "FR")
    protected val askedForNames = mutableListOf<GridPoint>()

    /** Its service can take a while, too. */
    protected var naming: suspend () -> Unit = {}
    protected var language: Locale = Locale.ENGLISH

    /** Looking for the phone can take a while. */
    protected var locating: suspend () -> Unit = {}
    protected lateinit var database: WeatherDatabase

    protected val http by lazy { newHttp() }

    /** What Android says about the network. The server can still break a connection when there is one. */
    protected fun setNetwork(isThere: Boolean) {
        val manager = ApplicationProvider.getApplicationContext<Context>().getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).setDefaultNetworkActive(isThere)
    }

    /** Every source has its own limits, as in the app. So the requests to one source do not wait for those to another. */
    private fun newHttp(): LimitedHttp {
        val now = { clock.time.toEpochMilli() }
        return LimitedHttp(
            OkHttpClient(), RequestLimiter(MemoryLimiterStore(), 30, 2_000, now = now, uptime = now), now, now, firstPause = 1.milliseconds,
            hasNetwork = ApplicationProvider.getApplicationContext<Context>()::hasNetwork,
        )
    }

    protected val forecasts by lazy { ForecastRepository(database.forecasts(), http, server.url("/"), testJson, clock, Dispatchers.Default) }
    protected val access by lazy { MeteoFranceAccess(ApplicationProvider.getApplicationContext<Context>().settings) }
    protected val observations by lazy {
        ObservationRepository(database.observations(), newHttp(), server.url("/"), testJson, clock, access) { key }
    }
    protected val weather by lazy { WeatherRepository(forecasts, observations, places, clock) }
    protected val finder by lazy { PlaceFinder(cities, towns, database.geocodes(), http, server.url("/"), testJson, clock, ::simplified) }
    protected val places by lazy {
        PlaceRepository(database, finder, clock, locations, { point -> askedForNames += point; naming(); name }, realZones, { language }, { if (language.language == "zh") "${it}附近" else "Near $it" })
    }

    /** To be called before the test, not lazily: WorkManager runs the coroutines of the test while it starts. */
    protected fun newRefresher(context: Context): WidgetRefresher {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val settings = Settings(context.settings)
        val widgets = Widgets(context, places, weather, database.refreshLog(), settings, clock)
        val schedule = WidgetSchedule(WorkManager.getInstance(context), clock, settings)
        return WidgetRefresher(context, places, weather, database.refreshLog(), widgets, schedule, clock)
    }

    @Before
    fun startBackend() {
        database = Room.inMemoryDatabaseBuilder<WeatherDatabase>(ApplicationProvider.getApplicationContext<Context>())
            .setDriver(AndroidSQLiteDriver()).build()
        // When the first query is cancelled while Room opens the database, Room opens it again and believes that the tables are there.
        // In a file they are. In the memory it is a new database without any table.
        test { database.places().currentLocation() }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = special(request) ?: answers[request.url.encodedPath] ?: MockResponse(code = 404)
        }
        server.start()
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_full.json"))
        answers["/v1/search"] = MockResponse(body = fixture("openmeteo/search_zh.json"))
        answers["/DPObs/v2/liste-stations"] = MockResponse(body = fixture("meteofrance/stations.csv"))
        answers["/DPObs/v2/station/infrahoraire-6m"] = MockResponse(body = fixture("meteofrance/observation_v2_from_documentation.json"))
    }

    @After
    fun stopBackend() {
        setNetwork(isThere = true)
        server.close()
        database.close()
    }

    /** To be called before [stopBackend] closes the database. */
    protected fun end(scope: CoroutineScope, vararg models: ViewModel) = end(models.map { it.viewModelScope } + scope)

    /** The weather of a point is only kept while a place is there. */
    protected suspend fun phoneIsAt(point: GridPoint) {
        val id = database.places().currentLocation()?.id ?: 0
        database.places().put(PlaceRow(id, isCurrentLocation = true, "", null, null, null, "Europe/Paris", point.id, sortOrder = 0, updatedAt = 0))
    }

    /** Fails instead of waiting for ever when something never comes. */
    protected fun test(block: suspend () -> Unit) = runBlocking { withTimeout(1.minutes) { block() } }

    private companion object {
        /** The real list. Read once for all tests. */
        val cities = Cities { File("src/main/assets/cities.tsv").inputStream() }
        val towns = Towns { File("src/main/assets/towns.tsv").inputStream() }
    }
}
