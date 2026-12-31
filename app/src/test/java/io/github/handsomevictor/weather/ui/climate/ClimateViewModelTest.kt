package io.github.handsomevictor.weather.ui.climate

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateTestBase
import io.github.handsomevictor.weather.data.repo.HistoryDownload
import io.github.handsomevictor.weather.domain.Place
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The page with a real database and a local web server. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ClimateViewModelTest : ClimateTestBase() {
    private val paris = place("Paris")
    private val rio = place("Rio de Janeiro", GridPoint.of(-22.9519, -43.2105), "America/Sao_Paulo")
    private val saved = MutableStateFlow(listOf(paris))
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = Settings(context.settings)
    private val onPage by lazy { ClimatePlaces(database.climate(), saved, finder, clock) }
    private val models = mutableListOf<ClimateViewModel>()

    /** A new one, with a new repository, is what the page has after a restart of the app. */
    private fun model(handle: SavedStateHandle = SavedStateHandle(), isRestart: Boolean = false): ClimateViewModel {
        val repository = if (isRestart) climateRepository() else climates
        return ClimateViewModel(context, handle, onPage, repository, settings, clock).also { models += it }
    }

    /** When something does not come, this says how far everything was. The log of CI would only know that it was late. */
    private suspend fun ClimateViewModel.waitFor(condition: (ClimateState) -> Boolean): ClimateState {
        withTimeoutOrNull(10_000) { state.first { it != null && condition(it) } }?.let { return it }
        val page = state.value?.run { "${places.map { it.key.name }}, ${downloads.map { it.text }}" }
        val years = withTimeoutOrNull(2_000) { database.climate().years(paris.point.id).map { it.year } }
        throw AssertionError(
            "This does not come. On the page: $page. Downloads: ${climates.downloads.value}. Requests: $asked. Years of Paris: $years",
        )
    }

    // The test itself waits on the main thread.
    @Before
    fun useOtherThreads() = Dispatchers.setMain(Dispatchers.Default)

    /** The store lives as long as the test process. */
    @Before
    fun forgetSettings() = runBlocking<Unit> { context.settings.edit { it.clear() } }

    @After
    fun stopModels() {
        end(scope, *models.toTypedArray())
        Dispatchers.resetMain()
    }

    @Test
    fun `the first saved place is loaded as soon as the page is on the screen, and not before`() = test {
        val model = model()
        delay(300)
        assertTrue(asked.isEmpty())
        val states = CopyOnWriteArrayList<ClimateState?>()
        val watching = scope.launch { model.state.collect { states += it } }
        val ready = model.waitFor { it.pages != null }
        assertEquals("Paris", ready.places.single().key.name)
        assertNull("alone it needs no colour", ready.places.single().key.slot)
        assertEquals("January comes next", 1, ready.nextMonth)
        assertTrue(ready.downloads.isEmpty())
        assertTrue("2023–2025" in ready.pages!!.note)
        // A download without its card, or a card without a state, would be a hole in the page.
        val shown = states.filterNotNull()
        assertTrue(shown.all { it.pages != null || it.downloads.size == 1 })
        assertEquals("Downloading the data of 2025, 1/3", shown.first().downloads.single().text)
        watching.cancel()
    }

    @Test
    fun `a second look needs no request, whatever the month is`() = test {
        model().waitFor { it.pages != null }
        withTimeout(10_000) { climates.climate(eiffelTower).first { it?.unfinished != null } }
        val requests = server.requestCount
        val model = model(isRestart = true)
        val pages = model.waitFor { it.pages != null }.pages!!
        assertEquals(12, pages.months.size)
        for (month in 1..12) model.showMonth(month)
        model.showYear()
        delay(300)
        assertEquals(requests, server.requestCount)
    }

    @Test
    fun `without a connection the saved place is there, and another one says what is wrong`() = test {
        model().waitFor { it.pages != null }
        withTimeout(10_000) { climates.climate(eiffelTower).first { it?.unfinished != null } }
        server.close()
        setNetwork(isThere = false)
        val model = model(isRestart = true)
        assertTrue(model.waitFor { it.pages != null }.downloads.isEmpty())
        onPage.add(rio)
        val both = model.waitFor { state -> state.downloads.any { it.action == DownloadAction.Retry } }
        assertEquals("There is no internet connection.", both.downloads.single().text)
        assertEquals("the other place stays", listOf("Paris"), both.pages!!.places.map { it.name })
        assertEquals(listOf(0, 1), both.places.map { it.key.slot })
    }

    @Test
    fun `cancelling stops the download, and it goes on where it was`() = test {
        held["2024-01-01..2024-12-31"] = CountDownLatch(1)
        val model = model()
        val watching = scope.launch { model.state.collect {} }
        assertEquals("Downloading the data of 2024, 2/3", model.waitFor { it.downloads.singleOrNull()?.done == 1 }.downloads.single().text)
        model.cancel(paris)
        val stopped = model.waitFor { it.downloads.single().action == DownloadAction.Continue }
        assertEquals("The download was cancelled. 1 of 3 years are there.", stopped.downloads.single().text)
        held.remove("2024-01-01..2024-12-31")!!.countDown()
        // Neither another place nor the way back to the page starts it again.
        onPage.add(rio)
        model.waitFor { it.places.size == 2 && it.pages != null }
        assertEquals(HistoryDownload.Stopped(1), climates.downloads.value[paris.point.id])

        clock.time += Duration.ofMinutes(2)
        asked.clear()
        model.load(paris)
        model.waitFor { it.downloads.isEmpty() }
        assertTrue("2025 is there already: $asked", asked.none { it.startsWith("2025") })
        watching.cancel()
    }

    @Test
    fun `another unit changes the texts at once and needs no request`() = test {
        val model = model()
        val before = model.waitFor { it.pages != null }.pages!!.year.table.first().values.single()
        val requests = server.requestCount
        settings.setTemperatureUnit(TemperatureUnit.Fahrenheit)
        val after = model.waitFor { it.pages!!.year.table.first().values.single() != before }.pages!!.year.table.first().values.single()
        assertEquals(TemperatureUnit.Fahrenheit.fromCelsius(before.dropLast(1).toDouble()), after.dropLast(1).toDouble(), 0.15)
        assertEquals(requests, server.requestCount)
    }

    @Test
    fun `the page begins with the whole year, and a month that was chosen stays after a restart`() = test {
        val handle = SavedStateHandle()
        val model = model(handle)
        assertTrue(model.view.value.isYear)
        model.showMonth(7)
        assertFalse(model.view.value.isYear)
        assertEquals(ClimateView(month = 7, cameFromYear = true), model(SavedStateHandle(handle.keys().associateWith { handle[it] })).view.value)
    }

    @Test
    fun `another page opens a place with its whole year`() = test {
        val model = model()
        model.showMonth(7)
        onPage.open(rio)
        withTimeout(10_000) { model.view.first { it == ClimateView(isYear = true, visit = 1) } }
        assertEquals(listOf("Rio de Janeiro"), model.waitFor { it.pages != null }.places.map { it.place.name })
        assertEquals("only looked at", listOf<Place>(paris), saved.value)
    }

    @Test
    fun `the page starts from the beginning for a place that another page opened before it existed`() = test {
        val handle = SavedStateHandle()
        model(handle).run {
            showMonth(7)
            viewModelScope.cancel()
        }
        // After a restart, the weather page is there first.
        onPage.open(rio)
        val after = model(SavedStateHandle(handle.keys().associateWith { handle[it] }), isRestart = true)
        withTimeout(10_000) { after.view.first { it == ClimateView(visit = 1) } }
        // Once is enough.
        after.showMonth(9)
        val later = model(isRestart = true)
        delay(300)
        assertEquals(ClimateView(), later.view.value)
    }

    @Test
    fun `a cancelled download stays cancelled after a restart, until the user goes on`() = test {
        held["2024-01-01..2024-12-31"] = CountDownLatch(1)
        val before = model()
        before.waitFor { it.downloads.singleOrNull()?.done == 1 }
        before.cancel(paris)
        before.waitFor { it.downloads.single().action == DownloadAction.Continue }
        held.remove("2024-01-01..2024-12-31")!!.countDown()
        clock.time += Duration.ofMinutes(2)
        delay(300)
        asked.clear()

        val after = model(isRestart = true)
        val states = CopyOnWriteArrayList<ClimateState>()
        val watching = scope.launch { after.state.collect { state -> state?.let { states += it } } }
        after.waitFor { it.downloads.isNotEmpty() }
        delay(300)
        assertEquals(emptyList<String>(), asked)
        // Not even for a moment does it say something else.
        val texts = states.flatMap { it.downloads }.map { it.text }.distinct()
        assertEquals(listOf("The download was cancelled. 1 of 3 years are there."), texts)
        after.load(paris)
        after.waitFor { it.downloads.isEmpty() && it.pages != null }
        assertEquals(listOf("2024-01-01..2024-12-31", "2023-01-01..2023-12-31"), asked.filter { it.endsWith("12-31") })
        watching.cancel()
        assertEquals("nothing is left of it", 0, database.climate().countStops(paris.point.id))
    }

    @Test
    fun `who chooses a cancelled place again wants to see it`() = test {
        held["2025-01-01..2025-12-31"] = CountDownLatch(1)
        onPage.add(rio)
        climates.load(rio)
        climates.waitFor(rio) { it is HistoryDownload.Running }
        climates.stop(rio.point)
        onPage.remove(rio.point)
        held.values.forEach { it.countDown() }
        val model = model()
        val watching = scope.launch { model.state.collect {} }
        model.waitFor { it.pages != null }
        ClimatePlacesViewModel(onPage, climates).choose(rio, replaces = null) {}
        model.waitFor { it.places.size == 2 && it.downloads.isEmpty() && it.pages!!.places.size == 2 }
        watching.cancel()
    }

    @Test
    fun `a place that cannot be loaded is requested once`() = test {
        // Without a network a request fails at once.
        for (year in 2023..2025) otherAnswers["$year-01-01..$year-12-31"] = MockResponse(code = 404)
        saved.value = emptyList()
        val choosing = ClimatePlacesViewModel(onPage, climates)
        choosing.choose(rio, replaces = null) {}
        delay(700)
        val model = model()
        val watching = scope.launch { model.state.collect {} }
        model.waitFor { it.downloads.singleOrNull()?.action == DownloadAction.Retry }
        delay(500)
        assertEquals(listOf("2025-01-01..2025-12-31"), asked)
        // Another place is a new request, but not for the one that has just failed.
        choosing.choose(place("Reykjavik", GridPoint.of(64.14, -21.9)), replaces = null) {}
        model.waitFor { state -> state.downloads.size == 2 && state.downloads.all { it.action == DownloadAction.Retry } }
        delay(500)
        assertEquals(2, asked.size)
        model.load(rio)
        withTimeout(10_000) { while (asked.size < 3) delay(20) }
        watching.cancel()
    }

    @Test
    fun `the page comes back as it was after the app was killed`() = test {
        val handle = SavedStateHandle()
        val model = model(handle)
        model.showMonth(3)
        model.showYear()
        assertEquals(ClimateView(month = 3, isYear = true), model.view.value)
        model.showMonth(8)
        assertEquals(ClimateView(month = 8, isYear = false, cameFromYear = true), model.view.value)
        val after = model(SavedStateHandle(handle.keys().associateWith { handle[it] }), isRestart = true)
        assertEquals(model.view.value, after.view.value)
    }

    @Test
    fun `without any place the page asks for one`() = test {
        saved.value = emptyList()
        val state = model().waitFor { true }
        assertTrue(state.places.isEmpty() && state.downloads.isEmpty() && state.pages == null)
        delay(300)
        assertEquals(0, server.requestCount)
    }
}
