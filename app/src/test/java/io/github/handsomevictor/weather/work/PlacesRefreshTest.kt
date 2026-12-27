package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.key
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Several places: each one is refreshed by itself, and has its own result. */
@RunWith(RobolectricTestRunner::class)
class PlacesRefreshTest : RepositoryTestBase() {
    private val rio = GridPoint.of(-22.95, -43.21)
    private val reykjavik = GridPoint.of(64.15, -21.94)
    private lateinit var refresher: WidgetRefresher

    @Before
    fun savePlaces() = test {
        refresher = newRefresher(ApplicationProvider.getApplicationContext())
        for ((order, place) in listOf("Rio de Janeiro" to rio, "Reykjavik" to reykjavik).withIndex()) {
            database.places().put(PlaceRow(0, false, place.first, null, null, null, "GMT", place.second.id, order, updatedAt = 0))
        }
    }

    private suspend fun place(point: GridPoint): Place = places.all.first().single { it.point == point }
    private suspend fun outcome(point: GridPoint) = refresher.status(place(point).key).first().outcome
    private suspend fun savedAt(point: GridPoint) = weather.weather(point).first()?.forecast?.fetchedAt

    private fun failFor(vararg points: GridPoint) {
        special = { request -> MockResponse(code = 404).takeIf { points.any { it.latitudeText == request.url.queryParameter("latitude") } } }
    }

    /** The places that were asked for since the last call. */
    private fun requests(): List<String?> = generateSequence { server.takeRequest(50, TimeUnit.MILLISECONDS) }
        .filter { it.url.encodedPath == "/v1/forecast" }.map { it.url.queryParameter("latitude") }.toList()

    @Test
    fun `a place that fails does not touch the others`() = test {
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = null)
        val first = clock.time
        for (point in listOf(eiffelTower, rio, reykjavik)) {
            assertEquals(RefreshOutcome.Updated, outcome(point))
            assertEquals(first, savedAt(point))
        }

        clock.time += Duration.ofHours(2)
        failFor(rio)
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = null)
        assertEquals(RefreshOutcome.SourceError, outcome(rio))
        assertEquals("the old weather stays", first, savedAt(rio))
        for (point in listOf(eiffelTower, reykjavik)) {
            assertEquals(RefreshOutcome.Updated, outcome(point))
            assertEquals(clock.time, savedAt(point))
        }

        // The user pulls down the page that has failed.
        special = { null }
        refresher.refresh(place(rio), RefreshTrigger.Pulled)
        assertEquals(RefreshOutcome.Updated, outcome(rio))
        assertEquals(clock.time, savedAt(rio))
    }

    @Test
    fun `the place in front of the user comes first, the others only when they are old`() = test {
        val visible = place(reykjavik).key
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = visible)
        assertEquals(reykjavik.latitudeText, requests().also { assertEquals(3, it.toSet().size) }.first())

        clock.time += Duration.ofMinutes(20)
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = visible)
        assertEquals(listOf(reykjavik.latitudeText), requests())

        clock.time += Duration.ofMinutes(5)
        refresher.refreshAll(RefreshTrigger.Reconnected, shown = visible)
        assertEquals("still new enough", emptyList<String>(), requests())

        clock.time += Duration.ofMinutes(50)
        refresher.refreshAll(RefreshTrigger.Reconnected, shown = null)
        assertEquals("that of the third is 55 minutes old", setOf(eiffelTower.latitudeText, rio.latitudeText), requests().toSet())
    }

    @Test
    fun `nobody waits until the phone is found`() = test {
        val found = CompletableDeferred<Unit>()
        locating = { found.await() }
        coroutineScope {
            launch { refresher.refreshAll(RefreshTrigger.AppOpened, shown = null) }
            for (point in listOf(rio, reykjavik)) {
                assertEquals(RefreshOutcome.Updated, refresher.status(place(point).key).mapNotNull { it.outcome }.first())
            }
            assertEquals(RefreshStatus(listOf(RefreshTrigger.AppOpened)), refresher.status(HERE).first())
            found.complete(Unit)
        }
        assertEquals(RefreshOutcome.Updated, outcome(eiffelTower))
    }

    @Test
    fun `a page does not wait for ever, and shows what comes later`() = test {
        refresher.patience = 200.milliseconds
        for ((page, expected) in listOf(null to RefreshOutcome.NoPlace, place(rio) to RefreshOutcome.Unreachable)) {
            val answered = CompletableDeferred<Unit>()
            locating = { answered.await() }
            special = { runBlocking { answered.await() }.let { null } }
            coroutineScope {
                launch { refresher.refresh(page, RefreshTrigger.Pulled) }
                assertEquals(RefreshStatus(emptyList(), expected), refresher.status(page.key).first { it.outcome != null })
                answered.complete(Unit)
            }
            assertEquals(RefreshStatus(emptyList(), RefreshOutcome.Updated), refresher.status(page.key).first())
        }
    }

    /** The connection breaks before the answer. */
    private fun breakFor(vararg points: GridPoint) {
        val broken = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        special = { request -> broken.takeIf { points.any { it.latitudeText == request.url.queryParameter("latitude") } } }
    }

    private suspend fun saveMorePlaces(): List<GridPoint> {
        val more = listOf("Tokyo" to GridPoint.of(35.68, 139.69), "New York" to GridPoint.of(40.71, -74.01))
        for ((order, place) in more.withIndex()) {
            database.places().put(PlaceRow(0, false, place.first, null, null, null, "GMT", place.second.id, order + 2, updatedAt = 0))
        }
        return listOf(eiffelTower, rio, reykjavik) + more.map { it.second }
    }

    @Test
    fun `a broken connection of one place does not stop the others, wherever it is`() = test {
        val all = saveMorePlaces()
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = null)
        val savedAt = all.associateWith { clock.time }.toMutableMap()
        for (trigger in listOf(RefreshTrigger.AppOpened, RefreshTrigger.Reconnected)) for (shown in all) for (broken in all) {
            clock.time += Duration.ofHours(2)
            breakFor(broken)
            refresher.refreshAll(trigger, shown = place(shown).key)
            for (point in all - broken) savedAt[point] = clock.time
            val case = "$trigger, ${place(shown).name} is open, ${place(broken).name} is broken"
            assertEquals(case, savedAt, all.associateWith { savedAt(it) })
            assertEquals(case, RefreshOutcome.Unreachable, outcome(broken))
        }
    }

    @Test
    fun `a bad network does not cost much`() = test {
        val all = saveMorePlaces()
        position = null
        breakFor(*all.toTypedArray())
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = place(rio).key)
        val tries = requests().groupingBy { it }.eachCount()
        assertEquals("only the one in front of the user is tried again", listOf(4, 1, 1, 1), all.drop(1).map { tries[it.latitudeText] })
        assertEquals(List(4) { RefreshOutcome.Unreachable }, all.drop(1).map { outcome(it) })

        // As soon as one place has an answer, the next one gets its retries again.
        clock.time += Duration.ofHours(2)
        breakFor(rio, all[4])
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = place(rio).key)
        val again = requests().groupingBy { it }.eachCount()
        assertEquals("the one after the failure, and the one after that", listOf(1, 1), listOf(all[2], all[3]).map { again[it.latitudeText] })
        assertTrue("$again", again.getValue(all[4].latitudeText) >= 4)
    }

    @Test
    fun `without a network not every place is tried`() = test {
        val (_, _, _, tokyo) = saveMorePlaces()
        position = null
        breakFor(rio, reykjavik, tokyo)
        setNetwork(isThere = false)
        refresher.refreshAll(RefreshTrigger.AppOpened, shown = place(rio).key)
        val gone = RefreshOutcome.NoConnection
        assertEquals("the one in front of the user", listOf(gone, null, null), listOf(rio, reykjavik, tokyo).map { outcome(it) })
        refresher.refreshWhenOld(place(tokyo))
        assertEquals("when its page is opened", gone, outcome(tokyo))
    }

    @Test
    fun `a measurement comes also when the forecast does not`() = test {
        key = "k"
        refresher.refresh(place = null, RefreshTrigger.Pulled)
        val first = database.observations().get(eiffelTower.id)!!.fetchedAt
        clock.time += Duration.ofHours(2)
        breakFor(eiffelTower)
        // The forecast has failed long before.
        val station = "/DPObs/v2/station/infrahoraire-6m"
        answers[station] = answers.getValue(station).newBuilder().headersDelay(2, TimeUnit.SECONDS).build()
        assertEquals(RefreshOutcome.Unreachable, refresher.refresh(place = null, RefreshTrigger.Pulled))
        assertEquals(first + Duration.ofHours(2).seconds, database.observations().get(eiffelTower.id)!!.fetchedAt)
    }

    @Test
    fun `a page that is opened is refreshed when its weather is old`() = test {
        refresher.refreshWhenOld(place(rio))
        assertEquals(listOf(rio.latitudeText), requests())
        clock.time += Duration.ofMinutes(59)
        refresher.refreshWhenOld(place(rio))
        assertEquals(emptyList<String>(), requests())
        clock.time += Duration.ofMinutes(2)
        refresher.refreshWhenOld(place(rio))
        assertEquals(listOf(rio.latitudeText), requests())
    }

    @Test
    fun `only the place of the widgets is in their log`() = test {
        suspend fun logged() = database.refreshLog().observe().first().map { it.trigger }
        // As long as the phone was not found, they show the first saved place.
        refresher.refresh(place(rio), RefreshTrigger.Pulled)
        assertEquals(listOf("Pulled"), logged())
        refresher.refresh(place = null, RefreshTrigger.AppOpened)
        assertEquals(listOf("AppOpened", "Pulled"), logged())
        refresher.refresh(place(rio), RefreshTrigger.Pulled)
        assertEquals(listOf("AppOpened", "Pulled"), logged())
        refresher.refreshAll(RefreshTrigger.Reconnected, shown = null)
        assertEquals(listOf("Reconnected", "AppOpened", "Pulled"), logged())
    }

    @Test
    fun `opening the app often does not push the refreshes in the background out of the log`() = test {
        suspend fun logged() = database.refreshLog().observe().first().groupingBy { it.trigger }.eachCount()
        repeat(12) {
            clock.time += Duration.ofHours(1)
            refresher.refresh(RefreshTrigger.Hourly)
        }
        repeat(15) { refresher.refresh(RefreshTrigger.AppOpened, inApp = true) }
        assertEquals(mapOf("Hourly" to 10, "AppOpened" to 10), logged())
    }

    @Test
    fun `a saved place gets the time zone of its forecast`() = test {
        assertEquals("GMT", place(rio).timezone)
        assertNull(savedAt(rio))
        refresher.refresh(place(rio), RefreshTrigger.Pulled)
        assertNotNull(savedAt(rio))
        // That of the saved answer, which is from Paris.
        assertEquals("Europe/Paris", place(rio).timezone)
    }
}
