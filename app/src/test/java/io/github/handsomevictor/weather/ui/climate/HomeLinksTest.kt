package io.github.handsomevictor.weather.ui.climate

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateTestBase
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the weather page shows about the past. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeLinksTest : ClimateTestBase() {
    private val paris = place("Paris")

    private val models = mutableListOf<ClimateLinkViewModel>()

    /** A new one, with a new repository, is what the page has after a restart of the app. */
    private fun model() =
        ClimateLinkViewModel(ClimatePlaces(database.climate(), flowOf(listOf(paris)), finder, clock), climateRepository()).also { models += it }

    // The test itself waits on the main thread.
    @Before
    fun useOtherThreads() = Dispatchers.setMain(Dispatchers.Default)

    @After
    fun stopModels() {
        end(scope, *models.toTypedArray())
        Dispatchers.resetMain()
    }

    private suspend fun ClimateLinkViewModel.lastDay() = withTimeout(10_000) { lastYear(paris).first { it != null } }!!

    @Test
    fun `the link opens the page when the place is already on it`() = test {
        val places = ClimatePlaces(database.climate(), flowOf(listOf(paris)), finder, clock)
        val rome = place("Rome", GridPoint.of(41.9, 12.5), "Europe/Rome")
        val opened = CompletableDeferred<List<String>>()
        model().open(rome) { runBlocking { opened.complete(places.shown.first().map { it.place.name }) } }
        assertEquals(listOf("Rome"), withTimeout(10_000) { opened.await() })
    }

    @Test
    fun `this day last year is requested once`() = test {
        val lastYear: LocalDate = clock.time.atZone(clock.zone).toLocalDate().minusYears(1)
        val day = model().lastDay()
        assertEquals(lastYear, day.date)
        // The invented place has 8 degrees between day and night.
        assertEquals(8.0, day.maxTemperature!! - day.minTemperature!!, 0.02)
        assertEquals(listOf("$lastYear..${lastYear.plusDays(13)}"), asked.toList())
        val later = model()
        assertEquals(lastYear, later.lastDay().date)
        assertEquals("there at once when the page comes back", lastYear, later.lastYear(paris.copy(name = "Paris 7")).value?.date)
        delay(300)
        assertEquals("the second time it is saved", 1, server.requestCount)
    }

    @Test
    fun `without a connection nothing is said about it`() = test {
        server.close()
        assertNull(withTimeoutOrNull(1_000) { model().lastYear(paris).first { it != null } })
    }
}
