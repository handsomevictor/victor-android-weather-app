package io.github.handsomevictor.weather.ui.places

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import io.github.handsomevictor.weather.FakeAlerts
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.notify.AlertNotifier
import io.github.handsomevictor.weather.ui.weather.WeatherViewModel
import io.github.handsomevictor.weather.work.AlertPolling
import io.github.handsomevictor.weather.work.AlertSchedule
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Collections
import java.util.Locale
import kotlin.time.Duration.Companion.minutes

/** What the list of places and the search do, with a real database. */
@RunWith(RobolectricTestRunner::class)
class PlacesModelTest : RepositoryTestBase() {
    private val open = OpenPlace()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var refresher: WidgetRefresher
    private lateinit var model: PlacesViewModel
    private lateinit var search: PlaceSearchModel
    private var page: WeatherViewModel? = null

    @Before
    fun startModels() {
        Dispatchers.setMain(Dispatchers.Default)
        refresher = newRefresher(context)
        model = PlacesViewModel(places, weather, refresher, open, Settings(context.settings), clock, scope)
        search = PlaceSearchModel(places)
    }

    @After
    fun stopModels() {
        end(scope, *listOfNotNull(model, search, page).toTypedArray())
        Dispatchers.resetMain()
    }

    private suspend fun find(name: String) = finder.known(name, Locale.ENGLISH).first()
    private suspend fun items(wanted: (List<PlaceItem>) -> Boolean) = model.items.filterNotNull().first(wanted)

    @Test
    fun `a new place is open at once and gets its weather`() = test {
        assertEquals(emptyList<PlaceItem>(), items { true })
        val id = (model.add(find("Tokyo")) as AddResult.Added).id
        assertEquals(id, open.wanted.value)
        assertEquals(listOf(id), places.all.first().map { it.id })
        val item = items { all -> all.any { it.temperature != null } }.single()
        assertEquals(listOf("Tokyo", "Japan", "9°"), item.run { listOf(name, country, temperature) })

        open.onShown(HERE)
        assertEquals(AddResult.AlreadyThere(id), model.add(find("Tokyo")))
        assertEquals("the user wants to see it", id, open.wanted.value)
    }

    /** Otherwise the first page is on the screen for a moment when the user comes back from the search. */
    @Test
    fun `the page of a new place is there before the search closes`() = test {
        open.patience = 1.minutes
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        val alerts = FakeAlerts()
        val (notifier, plan) = AlertNotifier(context, alerts, clock) to AlertSchedule(context, WorkManager.getInstance(context), clock)
        val polling = AlertPolling(alerts, AlertSettings(context.settings), places, notifier, plan, clock, scope)
        val page = WeatherViewModel(context, refresher, polling, clock, scope, open, places, weather, Settings(context.settings))
            .also { this.page = it }
        assertEquals(listOf(HERE), page.pages.filterNotNull().first())
        for (name in listOf("Tokyo", "Cairo", "Oslo", "Lima")) {
            val id = (model.add(find(name)) as AddResult.Added).id
            val pages = page.pages.value!!
            assertEquals("$name in $pages", id, open.firstOf(pages))
            assertEquals(name, page.state(id).value?.title)
            open.onShown(id)
        }
    }

    @Test
    fun `the place where the phone is comes first, a deleted one comes back with its weather`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        val id = (model.add(find("Tokyo")) as AddResult.Added).id
        items { it.size == 2 && it[1].temperature != null }.let { assertEquals(listOf(HERE, id), it.map { item -> item.key }) }
        special = { MockResponse(code = 404) }
        val removed = model.remove(id)!!
        assertEquals(listOf("Paris"), items { it.size == 1 }.map { it.name })
        assertNull(model.remove(id))
        model.restore(removed)
        assertEquals("9°", items { it.size == 2 && it[1].temperature != null }[1].temperature)
    }

    @Test
    fun `the search shows what the app knows at once, and asks when the user stops typing`() = test {
        special = { MockResponse(body = fixture("openmeteo/search_en.json")) }
        val states = Collections.synchronizedList(mutableListOf<SearchState>())
        val screen = scope.launch { search.state.collect { states += it } }
        for (text in listOf("R", "Re", "Reykj")) search.search(text, Locale.ENGLISH)
        val answer = search.state.first { it.text == "Reykj" && !it.isSearching }
        screen.cancel()
        // The list of the app writes the name with its accent, and has no airports.
        assertEquals(listOf("Reykjavík", "Reykjavik Airport"), answer.found.map { it.name }.take(2))
        assertNull(answer.message)
        assertEquals(1, server.requestCount)
        assertTrue("$states", states.first { it.text == "Reykj" }.run { isSearching && found.first().name == "Reykjavík" })
    }

    @Test
    fun `one letter is too short, and the search says so when nobody types on`() = test {
        val states = Collections.synchronizedList(mutableListOf<SearchState>())
        val screen = scope.launch { search.state.collect { states += it } }
        search.search("T", Locale.ENGLISH)
        val state = withTimeout(5_000) { search.state.first { it.message != null } }
        assertEquals(SearchState("T", message = R.string.search_too_short), state)

        search.search("", Locale.ENGLISH)
        search.state.first { it.text.isEmpty() }
        states.clear()
        search.search("O", Locale.ENGLISH)
        search.state.first { it.text == "O" }
        search.search("Os", Locale.ENGLISH)
        search.state.first { it.text == "Os" && !it.isSearching }
        assertTrue("$states", states.none { it.message == R.string.search_too_short })
        assertEquals("only for the two letters", 1, server.requestCount)
        // One character is a whole name in Chinese, or the beginning of one.
        search.search("东", Locale.CHINESE)
        assertEquals(null, withTimeout(5_000) { search.state.first { it.text == "东" && it.found.isNotEmpty() } }.message)
        screen.cancel()
    }

    @Test
    fun `the search says why there is nothing`() = test {
        val screen = scope.launch { search.state.collect {} }
        suspend fun answer(text: String): SearchState {
            search.search(text, Locale.ENGLISH)
            return search.state.first { it.text == text && !it.isSearching }
        }
        special = { MockResponse(body = "{}") }
        assertEquals(R.string.search_nothing, answer("xqzw").message)
        special = { MockResponse(code = 404) }
        assertEquals(R.string.search_failed, answer("xqzwa").message)
        special = { MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() }
        assertEquals("the phone has a network", R.string.search_failed, answer("Toky").message)
        setNetwork(isThere = false)
        val offline = answer("Tokyo")
        assertEquals(R.string.search_offline, offline.message)
        assertEquals("Tokyo", offline.found.first().name)
        screen.cancel()
    }
}
