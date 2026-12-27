package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.toRow
import io.github.handsomevictor.weather.data.remote.openmeteo.parseHistory
import io.github.handsomevictor.weather.domain.climate.MonthClimate
import io.github.handsomevictor.weather.domain.climate.UnfinishedYear
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
class ClimateRepositoryTest : ClimateTestBase() {
    private val paris = place("Paris")
    private val rio = place("Rio de Janeiro", GridPoint.of(-22.9519, -43.2105), "America/Sao_Paulo")
    private val fullYears = listOf("2025-01-01..2025-12-31", "2024-01-01..2024-12-31", "2023-01-01..2023-12-31")
    private val thisYear = "2026-01-01..2026-12-21"

    /** Loads everything, also the year that is not over. */
    private suspend fun loadAll(repository: ClimateRepository = climates) {
        repository.load(paris)
        withTimeout(10_000) { repository.climate(eiffelTower).first { it?.unfinished != null } }
    }

    @Test
    fun `three full years come one after the other, and then this year so far`() = test {
        assertNull(climates.climate(eiffelTower).first())
        loadAll()
        assertEquals(fullYears + thisYear, asked)
        assertEquals("one request at a time", 1, mostAtOnce.get())
        val climate = climates.climate(eiffelTower).first()!!
        assertEquals(listOf(2023, 2024, 2025), climate.years)
        assertEquals(UnfinishedYear(2026, LocalDate.of(2026, 12, 21)), climate.unfinished)
        assertEquals(29, climate.days.getValue(YearMonth.of(2024, 2)).size)
        assertEquals(21, climate.days.getValue(YearMonth.of(2026, 12)).size)
        assertEquals("only full years count", listOf(2023, 2024, 2025), climate.months[11].years)
        assertTrue(climates.downloads.value.isEmpty())
    }

    @Test
    fun `opening the same place again needs no request, also after a restart`() = test {
        loadAll()
        val requests = server.requestCount
        for (repository in listOf(climates, climateRepository())) {
            repository.load(paris)
            assertNotNull(repository.climate(eiffelTower).first())
            downloadsEnd()
            assertEquals(requests, server.requestCount)
        }
        // Not even some days later.
        clock.time += Duration.ofDays(6)
        climates.load(paris)
        downloadsEnd()
        assertEquals(requests, server.requestCount)
    }

    @Test
    fun `only the new days are added later`() = test {
        loadAll()
        asked.clear()
        clock.time = Instant.parse("2026-12-30T12:00:00Z")
        climates.load(paris)
        withTimeout(10_000) { climates.climate(eiffelTower).first { it?.unfinished?.lastDay == LocalDate.of(2026, 12, 28) } }
        assertEquals(listOf("2026-12-22..2026-12-28"), asked)

        // In the new year, 2026 becomes one of the three years. The new year itself comes with its own request.
        asked.clear()
        clock.time = Instant.parse("2027-02-01T12:00:00Z")
        assertEquals("the old statistics are there at once", listOf(2023, 2024, 2025), climates.climate(eiffelTower).first()!!.years)
        climates.load(paris)
        withTimeout(10_000) { climates.climate(eiffelTower).first { it?.unfinished?.year == 2027 } }
        assertEquals(listOf("2026-12-29..2026-12-31", "2027-01-01..2027-01-30"), asked)
        assertEquals(listOf(2024, 2025, 2026), climates.climate(eiffelTower).first()!!.years)
    }

    @Test
    fun `the progress counts the years`() = test {
        val gates = fullYears.associateWith { CountDownLatch(1) }
        held.putAll(gates)
        val states = CopyOnWriteArrayList<HistoryDownload?>()
        // Without a thread of its own it misses nothing.
        val watching = scope.launch(Dispatchers.Unconfined) { climates.downloads.collect { states += it[paris.point.id] } }
        climates.load(paris)
        for ((done, year) in listOf(2025, 2024, 2023).withIndex()) {
            climates.waitFor(paris) { it == HistoryDownload.Running(year, done) }
            assertNull("half a download is nothing", climates.climate(eiffelTower).first())
            gates.getValue(fullYears[done]).countDown()
        }
        climates.waitFor(paris) { it == null }
        watching.cancel()
        val years = fullYears.indices.map { HistoryDownload.Running(2025 - it, done = it) }
        assertEquals("there is no other place to wait for", listOf(null) + years + null, states)
    }

    @Test
    fun `a stopped download goes on with the years that are missing`() = test {
        held[fullYears[1]] = CountDownLatch(1)
        climates.load(paris)
        climates.waitFor(paris) { it is HistoryDownload.Running && it.year == 2024 }
        climates.stop(paris.point)
        assertEquals(HistoryDownload.Stopped(done = 1), climates.downloads.value[paris.point.id])
        downloadsEnd()
        assertEquals("it stays stopped", HistoryDownload.Stopped(done = 1), climates.downloads.value[paris.point.id])
        assertNull(climates.climate(eiffelTower).first())

        held.remove(fullYears[1])!!.countDown()
        asked.clear()
        // Only the user goes on with it, also after a restart.
        for (repository in listOf(climates, climateRepository())) {
            assertEquals(HistoryDownload.Stopped(done = 1), repository.expected(paris))
            repository.load(paris)
            repository.waitFor(paris) { it == HistoryDownload.Stopped(done = 1) }
            downloadsEnd()
            assertEquals(emptyList<String>(), asked)
        }
        climates.forgetStop(paris.point)
        assertEquals(HistoryDownload.Running(2024, done = 1), climates.expected(paris))
        loadAll()
        assertEquals("2025 is there", listOf(fullYears[1], fullYears[2], thisYear), asked)
    }

    @Test
    fun `a year that was only half saved when the app was killed is loaded again`() = test {
        val half = parseHistory(testJson, history(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 8, 1))).days
        database.climate().putDays(half.map { it.toRow(paris.point.id) })
        assertNull(climates.climate(eiffelTower).first())
        loadAll()
        assertEquals(fullYears + thisYear, asked)
    }

    @Test
    fun `a failure keeps what is there and says why`() = test {
        val answers = listOf(
            MockResponse(code = 404) to FailureReason.SourceError,
            MockResponse(body = "{}") to FailureReason.UnreadableAnswer,
            MockResponse(body = "<html>") to FailureReason.UnreadableAnswer,
            // Cut off in August.
            MockResponse(body = history(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 8, 1))) to FailureReason.UnreadableAnswer,
        )
        // Each one at a place of its own, so that every state is a new one.
        val places = answers.indices.map { place("Place $it", GridPoint.of(40.0 + it, 2.0)) }
        for ((place, answer) in places zip answers) {
            otherAnswers[fullYears[1]] = answer.first
            climates.load(place)
            climates.waitFor(place) { it == HistoryDownload.Failed(answer.second, done = 1) }
            assertNull(climates.climate(place.point).first())
        }
        // The next try starts with the year that has failed.
        otherAnswers.clear()
        asked.clear()
        // Within a minute, the same request would get the same answer without asking.
        clock.time += Duration.ofMinutes(2)
        climates.load(places.last())
        withTimeout(10_000) { climates.climate(places.last().point).first { it?.unfinished != null } }
        assertEquals(listOf(fullYears[1], fullYears[2], thisYear), asked)
        assertNull(climates.downloads.value[places.last().point.id])
    }

    @Test
    fun `without a connection the saved places work and the others say so`() = test {
        loadAll()
        server.close()
        setNetwork(isThere = false)
        assertNotNull(climateRepository().climate(eiffelTower).first())
        climates.load(rio)
        climates.waitFor(rio) { it == HistoryDownload.Failed(FailureReason.NoConnection, done = 0) }
        assertNull(climates.climate(rio.point).first())
    }

    @Test
    fun `after a refusal of the source there are no more requests`() = test {
        otherAnswers[fullYears[0]] = MockResponse(code = 429)
        climates.load(paris)
        climates.waitFor(paris) { it == HistoryDownload.Failed(FailureReason.Paused, done = 0) }
        climates.load(paris)
        climates.load(rio)
        climates.waitFor(rio) { it == HistoryDownload.Failed(FailureReason.Paused, done = 0) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `places are loaded one after the other`() = test {
        val gate = CountDownLatch(1)
        held[fullYears[0]] = gate
        climates.load(paris)
        climates.waitFor(paris) { it is HistoryDownload.Running }
        climates.load(rio)
        climates.waitFor(rio) { it == HistoryDownload.Waiting(done = 0) }
        gate.countDown()
        climates.waitFor(paris) { it == null }
        climates.waitFor(rio) { it == null }
        assertEquals(1, mostAtOnce.get())
        assertNotNull(climates.climate(rio.point).first())
    }

    @Test
    fun `the last days come from the forecast when the archive does not have them`() = test {
        val gap = (18..21).map { LocalDate.of(2026, 12, it) }.toSet()
        otherAnswers[thisYear] = MockResponse(body = history(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 21), missing = gap))
        // The other source says something else for the days before. That does not matter.
        otherAnswers["past 5"] = MockResponse(body = history(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 23), warmer = 10.0))
        loadAll()
        assertEquals("past 5", asked.last())
        val december = climates.climate(eiffelTower).first()!!.days.getValue(YearMonth.of(2026, 12))
        assertEquals(LocalDate.of(2026, 12, 21), december.last().date)
        assertEquals(10.0, december[17].maxTemperature!! - december[16].maxTemperature!!, 0.2)
    }

    @Test
    fun `days that nobody has are asked for again later`() = test {
        val gap = (18..21).map { LocalDate.of(2026, 12, it) }.toSet()
        otherAnswers[thisYear] = MockResponse(body = history(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 21), missing = gap))
        otherAnswers["past 5"] = MockResponse(body = history(LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 23), missing = gap))
        loadAll()
        assertEquals(LocalDate.of(2026, 12, 17), climates.climate(eiffelTower).first()!!.unfinished!!.lastDay)
        asked.clear()
        otherAnswers.clear()
        clock.time += Duration.ofDays(4)
        climates.load(paris)
        withTimeout(10_000) { climates.climate(eiffelTower).first { it?.unfinished?.lastDay == LocalDate.of(2026, 12, 25) } }
        assertEquals(listOf("2026-12-18..2026-12-25"), asked)
    }

    @Test
    fun `the statistics are calculated once`() = test {
        loadAll()
        val rows = database.climate().stats(paris.point.id, 3)
        assertEquals((1..12).toList(), rows.map { it.month })
        assertEquals("2023,2024,2025", rows.first().years)
        val climate = climates.climate(eiffelTower).first()!!
        assertEquals(climate.months, rows.map { testJson.decodeFromString<MonthClimate>(it.json) })

        // What is saved is what is shown after a restart.
        val other = climate.months[0].copy(wetDays = 99.0)
        database.climate().putStats(listOf(rows[0].copy(json = testJson.encodeToString(other))))
        assertEquals(99.0, climateRepository().climate(eiffelTower).first()!!.months[0].wetDays)
        // Statistics that an older version of the app has written are calculated again.
        database.climate().putStats(listOf(rows[0].copy(json = "{}")))
        assertEquals(climate, climateRepository().climate(eiffelTower).first())
    }

    @Test
    fun `this day last year comes with two weeks at once`() = test {
        assertNull(climates.thisDayLastYear(paris).first())
        assertEquals(RefreshResult.Updated, climates.loadThisDayLastYear(paris))
        assertEquals(LocalDate.of(2025, 12, 23), climates.thisDayLastYear(paris).first()!!.date)
        clock.time += Duration.ofDays(13)
        assertEquals(RefreshResult.StillFresh, climates.loadThisDayLastYear(paris))
        assertNotNull(climates.thisDayLastYear(paris).first())
        assertEquals(listOf("2025-12-23..2026-01-05"), asked)
        // These few days are not a year.
        assertNull(climates.climate(eiffelTower).first())
        assertTrue(climates.downloads.value.isEmpty())
    }

    @Test
    fun `this day last year needs no request when the year is there`() = test {
        loadAll()
        val requests = server.requestCount
        assertEquals(RefreshResult.StillFresh, climates.loadThisDayLastYear(paris))
        assertEquals(LocalDate.of(2025, 12, 23), climates.thisDayLastYear(paris).first()!!.date)
        assertEquals(requests, server.requestCount)
    }

    @Test
    fun `the days are the ones at the place`() = test {
        val auckland = place("Auckland", GridPoint.of(-36.85, 174.76), "Pacific/Auckland")
        // Already the next day there.
        clock.time = Instant.parse("2026-06-30T13:00:00Z")
        climates.loadThisDayLastYear(auckland)
        climates.loadThisDayLastYear(rio)
        assertEquals(listOf("2025-07-01..2025-07-14", "2025-06-30..2025-07-13"), asked)
    }

    @Test
    fun `one year before a February 29 is a February 28`() = test {
        clock.time = Instant.parse("2028-02-29T12:00:00Z")
        climates.loadThisDayLastYear(paris)
        assertEquals(LocalDate.of(2027, 2, 28), climates.thisDayLastYear(paris).first()!!.date)
    }
}
