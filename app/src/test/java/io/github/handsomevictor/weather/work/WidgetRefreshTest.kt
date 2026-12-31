package io.github.handsomevictor.weather.work

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import io.github.handsomevictor.weather.FakeAlerts
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.RefreshLogRow
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.location.Position
import io.github.handsomevictor.weather.nextRequest
import io.github.handsomevictor.weather.notify.AlertNotifier
import io.github.handsomevictor.weather.widget.WidgetKind
import io.github.handsomevictor.weather.widget.WidgetState
import io.github.handsomevictor.weather.widget.Widgets
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** From the work request to the log and the plan for the next refresh. Only the network and the position are not real. */
@RunWith(RobolectricTestRunner::class)
class WidgetRefreshTest : RepositoryTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val work by lazy { WorkManager.getInstance(context) }
    private val settings = Settings(context.settings)
    private val widgets by lazy { Widgets(context, places, weather, database.refreshLog(), settings, clock) }
    private val schedule by lazy { WidgetSchedule(work, clock, settings) }
    private val refresher by lazy { WidgetRefresher(context, places, weather, database.refreshLog(), widgets, schedule, clock) }
    private val alerts = FakeAlerts()
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val polling by lazy {
        val (notifier, plan) = AlertNotifier(context, alerts, clock) to AlertSchedule(context, work, clock)
        AlertPolling(alerts, AlertSettings(context.settings), places, notifier, plan, clock, scope)
    }

    private val factory = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
            when (workerClassName) {
                RefreshWorker::class.java.name -> RefreshWorker(appContext, workerParameters, refresher, polling)
                else -> RedrawWorker(appContext, workerParameters, refresher)
            }
    }

    @After
    fun stop() = end(scope)

    /** The store lives as long as the test process, so it remembers the test before. */
    @Before
    fun forgetSettings() = test { context.settings.edit { it.clear() } }

    @Before
    fun startWork() = WorkManagerTestInitHelper.initializeTestWorkManager(
        context,
        Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(factory).setClock { clock.time.toEpochMilli() }.build(),
    )

    private fun addWidget(kind: WidgetKind = WidgetKind.Clock) {
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, kind.provider)
        shadowOf(manager).addInstalledProvider(AppWidgetProviderInfo().apply { this.provider = provider; initialLayout = R.layout.widget_empty })
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        assertTrue(manager.bindAppWidgetIdIfAllowed(NEXT_ID + kind.ordinal, provider))
        assertTrue(widgets.exist())
    }

    /** From now on it belongs to another app. */
    private fun removeWidget() {
        shadowOf(AppWidgetManager.getInstance(context)).bindAppWidgetId(NEXT_ID, ComponentName("example", "Widget"))
        assertFalse(widgets.exist())
    }

    /** Runs the work as WorkManager does, without waiting for its time. */
    private suspend fun run(trigger: RefreshTrigger, attempt: Int = 0) = TestListenableWorkerBuilder<RefreshWorker>(
        context, inputData = workDataOf(RefreshWorker.TRIGGER to trigger.name), runAttemptCount = attempt,
    ).setWorkerFactory(factory).build().doWork()

    private suspend fun log(): List<RefreshLogRow> = database.refreshLog().observe().first()
    private fun planned(): Map<String, Int> = WidgetSchedule.ALL.associateWith { planned(it).size }.filterValues { it > 0 }
    private fun planned(name: String): List<WorkInfo> = work.getWorkInfosForUniqueWork(name).get().filterNot { it.state.isFinished }
    private fun breakForecast() {
        answers["/v1/forecast"] = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
    }

    private fun offline() {
        breakForecast()
        setNetwork(isThere = false)
    }

    @Test
    fun `all refreshes of a whole day are recorded as successful`() = test {
        addWidget()
        schedule.start()
        val driver = WorkManagerTestInitHelper.getTestDriver(context)!!
        val outcomes = mutableListOf<String>()
        repeat(48) {
            val id = planned(WidgetSchedule.HOURLY).single().id
            val before = log().firstOrNull()?.id
            clock.time += Duration.ofMinutes(30)
            driver.setPeriodDelayMet(id)
            driver.setAllConstraintsMet(id)
            waitFor("refresh ${it + 1}") { log().firstOrNull()?.id != before && planned(WidgetSchedule.HOURLY).single().state == WorkInfo.State.ENQUEUED }
            outcomes += log().first().outcome
        }
        assertEquals(List(48) { "Updated" }, outcomes)
        assertEquals(List(10) { "Updated" }, log().map { it.outcome })
        assertEquals(48, server.requestCount)
        // Shortly after the next full or half hour, not half an hour after the last run.
        val next = Duration.ofMillis(planned(WidgetSchedule.HOURLY).single().nextScheduleTimeMillis % 1_800_000)
        assertTrue("$next", next in Duration.ofSeconds(30)..Duration.ofMinutes(4))
    }

    @Test
    fun `running the same work twice changes nothing and plans nothing twice`() = test {
        addWidget()
        schedule.start()
        assertEquals(ListenableWorker.Result.success(), run(RefreshTrigger.Hourly))
        val plan = WidgetSchedule.ALL.associateWith { planned(it).size }
        val shown = widgets.update()
        assertEquals(ListenableWorker.Result.success(), run(RefreshTrigger.Hourly))
        assertEquals(shown, widgets.update())
        assertEquals(plan, WidgetSchedule.ALL.associateWith { planned(it).size })
        assertTrue("$plan", plan.values.all { it <= 1 })
        assertEquals(1, server.requestCount)
        assertEquals(listOf("StillFresh", "Updated"), log().map { it.outcome })
        assertEquals(1, places.all.first().size)
    }

    @Test
    fun `a failed refresh keeps the old data and tries again only a few times`() = test {
        addWidget()
        run(RefreshTrigger.Hourly)
        val shown = widgets.update()!!
        clock.time += Duration.ofHours(2)
        answers["/v1/forecast"] = MockResponse(code = 404)
        for (attempt in 0..2) assertEquals(ListenableWorker.Result.retry(), run(RefreshTrigger.Hourly, attempt))
        assertEquals(ListenableWorker.Result.failure(), run(RefreshTrigger.Hourly, attempt = 3))
        assertEquals("SourceError", log().first().outcome)
        val now = widgets.update()!!
        assertEquals(WidgetState.Fresh, now.state)
        // The chart has moved on by two hours, with the numbers of the old forecast.
        assertEquals(shown.hours[2].hour.copy(temperature = null), now.hours[0].hour.copy(temperature = null))
        assertEquals(shown.hours.drop(3), now.hours.drop(1).take(9))
    }

    @Test
    fun `the open app gets the full forecast and learns how the refresh ended`() = test {
        assertEquals(RefreshStatus(), refresher.status(HERE).first())
        refresher.refresh(RefreshTrigger.Reconnected, inApp = true)
        assertEquals("16", server.nextRequest().url.queryParameter("forecast_days"))
        assertEquals(RefreshStatus(outcome = RefreshOutcome.Updated), refresher.status(HERE).first())

        clock.time += Duration.ofHours(2)
        refresher.refresh(RefreshTrigger.Hourly)
        assertEquals("7", server.nextRequest().url.queryParameter("forecast_days"))

        clock.time += Duration.ofHours(2)
        offline()
        refresher.refresh(RefreshTrigger.Pulled, inApp = true)
        assertEquals(RefreshStatus(outcome = RefreshOutcome.NoConnection), refresher.status(HERE).first())
    }

    @Test
    fun `without a connection one work waits for the network`() = test {
        addWidget()
        offline()
        repeat(2) { assertEquals(ListenableWorker.Result.failure(), run(RefreshTrigger.WidgetAdded)) }
        assertEquals(listOf("NoConnection", "NoConnection"), log().map { it.outcome })
        assertEquals(1, planned(WidgetSchedule.RECONNECTED).size)
        // Nothing was ever loaded, but the attempt is over: the widget asks for a tap.
        assertEquals(WidgetState.Expired, widgets.update()!!.state)
        // The work that waited may find a network that does not work.
        setNetwork(isThere = true)
        assertEquals(ListenableWorker.Result.retry(), run(RefreshTrigger.Reconnected))
        assertEquals("Unreachable", log().first().outcome)
    }

    @Test
    fun `alerts are checked along with the widgets, but not without a network`() = test {
        addWidget()
        run(RefreshTrigger.Hourly)
        assertEquals(listOf(CheckReason.WidgetRefresh), alerts.checks)
        clock.time += Duration.ofHours(2)
        breakForecast()
        run(RefreshTrigger.Hourly)
        assertEquals("only the forecast cannot be reached", 2, alerts.checks.size)
        assertEquals("and it is tried again", 1, planned(WidgetSchedule.RECONNECTED).size)
        clock.time += Duration.ofHours(2)
        offline()
        run(RefreshTrigger.Hourly)
        assertEquals(2, alerts.checks.size)
        assertEquals(listOf("NoConnection", "Unreachable"), log().map { it.outcome }.take(2))
    }

    @Test
    fun `without the position it uses the last place`() = test {
        addWidget()
        run(RefreshTrigger.AppOpened)
        val place = places.all.first().single()
        position = null
        clock.time += Duration.ofHours(1)
        assertEquals(ListenableWorker.Result.success(), run(RefreshTrigger.Hourly))
        assertEquals("Updated", log().first().outcome)
        assertEquals(place, places.all.first().single())
    }

    /** The last position gets old, and nobody would know that. */
    @Test
    fun `without the permission for the position, the widgets show the first saved place`() = test {
        addWidget()
        run(RefreshTrigger.AppOpened)
        val here = places.all.first().single()
        mayLocate = false
        position = null
        assertEquals("there is no other one", here, places.ofWidgets())
        places.add(FoundPlace("Tokyo", null, null, "JP", "Asia/Tokyo", GridPoint.of(35.66, 139.75), geonamesId = 1_850_147, language = "en"))
        val tokyo = places.ofWidgets()!!
        assertEquals("Tokyo", tokyo.name)

        clock.time += Duration.ofHours(1)
        val before = server.requestCount
        assertEquals(ListenableWorker.Result.success(), run(RefreshTrigger.Hourly))
        assertEquals("Updated", log().first().outcome)
        assertEquals(before + 1, server.requestCount)
        assertEquals("Tokyo", widgets.update()!!.place)
        mayLocate = true
        assertEquals(here.point, places.ofWidgets()!!.point)
    }

    @Test
    fun `a phone that was never located has no place`() = test {
        addWidget()
        position = null
        assertEquals(ListenableWorker.Result.failure(), run(RefreshTrigger.Hourly))
        assertEquals("NoPlace", log().single().outcome)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `before rain there is exactly one more refresh`() = test {
        addWidget()
        run(RefreshTrigger.Hourly)
        val rainy = widgets.update()!!.rainIsNear
        assertEquals(if (rainy) 1 else 0, planned(WidgetSchedule.RAIN).size)

        clock.time += Duration.ofHours(1)
        answers["/v1/forecast"] = MockResponse(body = withProbability(0))
        run(RefreshTrigger.Hourly)
        work.cancelUniqueWork(WidgetSchedule.RAIN)
        clock.time += Duration.ofHours(1)
        run(RefreshTrigger.Hourly)
        assertEquals(0, planned(WidgetSchedule.RAIN).size)

        clock.time += Duration.ofHours(1)
        answers["/v1/forecast"] = MockResponse(body = withProbability(80))
        repeat(3) { run(RefreshTrigger.Hourly) }
        val next = planned(WidgetSchedule.RAIN).single()
        assertEquals(Duration.ofMinutes(15), Duration.ofMillis(next.initialDelayMillis))
    }

    @Test
    fun `the work before rain plans the next one itself`() = test {
        addWidget()
        answers["/v1/forecast"] = MockResponse(body = withProbability(80))
        schedule.refreshBeforeRain(running = null)
        val driver = WorkManagerTestInitHelper.getTestDriver(context)!!
        repeat(3) { round ->
            val id = planned(WidgetSchedule.RAIN).single().id
            clock.time += Duration.ofMinutes(15)
            driver.setInitialDelayMet(id)
            driver.setAllConstraintsMet(id)
            waitFor("round $round") { planned(WidgetSchedule.RAIN).let { it.size == 1 && it.single().id != id } }
        }
        assertEquals(List(3) { "Updated" }, log().map { it.outcome })
    }

    @Test
    fun `without widgets nothing is planned`() = test {
        assertFalse(widgets.exist())
        run(RefreshTrigger.AppOpened)
        assertEquals(emptyMap<String, Int>(), planned())
    }

    @Test
    fun `a new widget is refreshed once, however often Android reports it`() = test {
        addWidget()
        repeat(3) {
            refresher.onWidgetsAppeared()
            waitFor("the first refresh") { log().isNotEmpty() && planned(WidgetSchedule.NOW).isEmpty() }
        }
        assertEquals(listOf("WidgetAdded"), log().map { it.trigger })
        // After a restart of the phone it is needed again.
        clock.time += Duration.ofMinutes(2)
        refresher.onWidgetsAppeared()
        waitFor("the second refresh") { log().size == 2 }
    }

    @Test
    fun `a new widget shows that it is loading, also when an earlier refresh found nothing`() = test {
        position = null
        addWidget()
        run(RefreshTrigger.AppOpened)
        assertEquals(WidgetState.Expired, widgets.update()!!.state)
        assertEquals(WidgetState.Loading, widgets.update(refreshing = true)!!.state)
    }

    @Test
    fun `a widget without weather says that it is loading until the refresh has ended`() = test {
        addWidget()
        position = null
        run(RefreshTrigger.Hourly)
        assertEquals(WidgetState.Expired, widgets.update()!!.state)
        val during = mutableListOf<WidgetState>()
        locating = { during += widgets.update()!!.state }
        run(RefreshTrigger.Hourly)
        assertEquals("nothing was found", WidgetState.Expired, widgets.update()!!.state)
        position = Position(eiffelTower, uncertaintyKm = 0.1)
        run(RefreshTrigger.Hourly)
        assertEquals(listOf(WidgetState.Loading, WidgetState.Loading), during)
        assertEquals(WidgetState.Fresh, widgets.update()!!.state)
        clock.time += Duration.ofMinutes(40)
        run(RefreshTrigger.Hourly)
        assertEquals("with weather, nothing on the home screen moves", WidgetState.Fresh, during.last())
    }

    @Test
    fun `it does not load for ever when nobody is there to end it`() = test {
        addWidget()
        position = null
        run(RefreshTrigger.Hourly)
        // Somebody stops the refresh.
        val hasBegun = CompletableDeferred<Unit>()
        locating = { hasBegun.complete(Unit).also { awaitCancellation() } }
        val refresh = scope.launch { refresher.refresh(RefreshTrigger.Hourly) }
        hasBegun.await()
        assertEquals(WidgetState.Loading, widgets.update()!!.state)
        refresh.cancelAndJoin()
        assertEquals(WidgetState.Expired, widgets.update()!!.state)
        // Android stops the whole app. The plan to draw it again is still there.
        assertEquals(clock.time + Duration.ofMinutes(2), widgets.update(refreshing = true)!!.changesAt)
        clock.time += Duration.ofMinutes(2)
        assertEquals(WidgetState.Expired, widgets.update()!!.state)
    }

    @Test
    fun `the plan follows the clock when it is set back`() = test {
        addWidget()
        schedule.start()
        clock.time -= Duration.ofHours(18)
        refresher.onClockChanged()
        val next = Instant.ofEpochMilli(planned(WidgetSchedule.HOURLY).single().nextScheduleTimeMillis)
        assertTrue("$next", Duration.between(clock.time, next) <= Duration.ofMinutes(60))
    }

    @Test
    fun `everything stops when the last widget is removed`() = test {
        addWidget()
        refresher.onWidgetsAppeared()
        assertEquals(1, planned(WidgetSchedule.HOURLY).size)
        removeWidget()
        refresher.onWidgetsRemoved()
        assertEquals(emptyMap<String, Int>(), planned())
    }

    @Test
    fun `nothing is left when the last widget is removed while the next work is being planned`() = test {
        lateinit var refresher: WidgetRefresher
        val watch = object : Clock() {
            /** Whoever asks for the time is about to plan something. */
            override fun instant(): Instant {
                if (widgets.exist()) {
                    removeWidget()
                    scope.launch(Dispatchers.Unconfined) { refresher.onWidgetsRemoved() }
                }
                return clock.time
            }
            override fun getZone() = clock.zone
            override fun withZone(zone: ZoneId?) = this
        }
        refresher = WidgetRefresher(context, places, weather, database.refreshLog(), widgets, WidgetSchedule(work, watch, settings), watch)
        val plans = mapOf<String, suspend () -> Unit>(
            "redraw" to { refresher.redraw() }, "next refresh" to refresher::planNextRefresh, "new widget" to refresher::onWidgetsAppeared,
        )
        for ((name, plan) in plans) {
            addWidget()
            plan()
            assertFalse(name, widgets.exist())
            assertEquals(name, emptyMap<String, Int>(), planned())
        }
    }

    @Test
    fun `the widgets are drawn again when time passes without new data`() = test {
        addWidget()
        run(RefreshTrigger.Hourly)
        val first = planned(WidgetSchedule.REDRAW).single()
        // 13:05 on the clock of the test: the next hour has begun.
        assertEquals(clock.time + Duration.ofMinutes(60), Instant.ofEpochMilli(first.nextScheduleTimeMillis))
        clock.time += Duration.ofMinutes(60)
        WorkManagerTestInitHelper.getTestDriver(context)!!.setInitialDelayMet(first.id)
        waitFor("the drawing") { planned(WidgetSchedule.REDRAW).let { it.size == 1 && it.single().id != first.id } }
        assertEquals(1, log().size)
    }

    private fun withProbability(value: Int) = fixture("openmeteo/forecast_full.json")
        .replace(Regex("\"precipitation_probability\":\\[[^]]*]")) { it.value.replace(Regex("(?<=[\\[,])\\d+"), "$value") }

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) {
        val end = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (!condition()) {
            check(System.nanoTime() < end) { "Waited too long for $what. Log: ${log()}" }
            delay(10)
        }
    }

    private companion object {
        const val NEXT_ID = 7
    }
}
