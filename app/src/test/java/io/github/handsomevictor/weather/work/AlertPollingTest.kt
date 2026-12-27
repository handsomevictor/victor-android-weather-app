package io.github.handsomevictor.weather.work

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import io.github.handsomevictor.weather.FakeAlerts
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.AlertFailure
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckInterval
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.notify.AlertNotifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.time.Instant
import java.util.Locale

/** When the app looks for alerts while it is closed. WorkManager and the plan are real, the answers are not. */
@RunWith(RobolectricTestRunner::class)
class AlertPollingTest : RepositoryTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val work by lazy { WorkManager.getInstance(context) }
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val alerts = FakeAlerts()
    private val settings by lazy { AlertSettings(context.settings) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val schedule by lazy { AlertSchedule(context, work, clock) }
    private val polling by lazy { AlertPolling(alerts, settings, places, AlertNotifier(context, alerts, clock), schedule, clock, scope) }

    private val factory = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
            when (workerClassName) {
                AlertWorker::class.java.name -> AlertWorker(appContext, workerParameters, polling)
                AlertTimeWorker::class.java.name -> AlertTimeWorker(appContext, workerParameters, schedule)
                AlertTimerWorker::class.java.name -> AlertTimerWorker(appContext, workerParameters)
                else -> AlertEndWorker(appContext, workerParameters, polling)
            }
    }
    private val driver by lazy { WorkManagerTestInitHelper.getTestDriver(context)!! }

    @Before
    fun startWork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(factory)
                .setClock { clock.time.toEpochMilli() }.build(),
        )
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        // One store for the whole process: it still has what the test before has chosen.
        runBlocking { context.settings.edit { it.clear() } }
    }

    @After
    fun stop() = end(scope)

    private fun planned(name: String): List<WorkInfo> = work.getWorkInfosForUniqueWork(name).get().filterNot { it.state.isFinished }
    private fun next(name: String): Duration =
        Duration.between(clock.time, Instant.ofEpochMilli(planned(name).single().nextScheduleTimeMillis))
    private fun alarmTimes(): List<String> = alarms.scheduledAlarms.map { Instant.ofEpochMilli(it.triggerAtMs).toString() }.sorted()
    private fun minutes(count: Long) = Duration.ofMinutes(count)
    private val works = with(AlertSchedule) { listOf(PERIODIC, TIMER, FIXED_TIME, FIXED_TIME_LATE, END) }

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) {
        val end = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (!condition()) {
            check(System.nanoTime() < end) { "Waited too long for $what: ${alerts.checks}, ${works.associateWith { planned(it) }}" }
            delay(10)
        }
    }

    // 13:05 in France.
    private val sixTimes = listOf(
        "2026-12-23T15:05:00Z", "2026-12-23T15:20:00Z", "2026-12-23T21:05:00Z",
        "2026-12-24T05:05:00Z", "2026-12-24T05:20:00Z", "2026-12-24T09:05:00Z",
    )

    @Test
    fun `with free battery settings the fixed times are exact alarms`() = test {
        polling.check(CheckReason.AppOpened)
        assertEquals(sixTimes, alarmTimes())
        assertTrue(alarms.scheduledAlarms.all { it.type == AlarmManager.RTC_WAKEUP && it.isAllowWhileIdle })
        assertEquals(0, planned(AlertSchedule.FIXED_TIME_LATE).size)
        // Planning again changes nothing.
        repeat(3) { polling.check(CheckReason.AppOpened) }
        assertEquals(sixTimes, alarmTimes())
    }

    @Test
    fun `otherwise a work takes their place`() = test {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        polling.check(CheckReason.AppOpened)
        assertEquals(emptyList<String>(), alarmTimes())
        assertEquals("15:05 UTC", minutes(180), next(AlertSchedule.FIXED_TIME_LATE))
    }

    @Test
    fun `it follows when the battery settings change`() = test {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        polling.restore()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        polling.restore()
        assertEquals(sixTimes to 0, alarmTimes() to planned(AlertSchedule.FIXED_TIME_LATE).size)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        polling.restore()
        assertEquals(emptyList<String>() to 1, alarmTimes() to planned(AlertSchedule.FIXED_TIME_LATE).size)
    }

    @Test
    fun `an alarm starts a check that waits for a network, and the next day is planned`() = test {
        clock.time = Instant.parse("2026-12-23T15:05:00Z")
        schedule.onFixedTime()
        assertEquals("2026-12-24T15:05:00Z", alarmTimes().last())
        val check = planned(AlertSchedule.FIXED_TIME).single()
        assertEquals(NetworkType.CONNECTED, check.constraints.requiredNetworkType)
        assertEquals(emptyList<CheckReason>(), alerts.checks)
        driver.setAllConstraintsMet(check.id)
        waitFor("the check") { alerts.checks == listOf(CheckReason.FixedTime) && planned(AlertSchedule.FIXED_TIME).isEmpty() }
    }

    @Test
    fun `without exact alarms the works follow each other the whole day`() = test {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        polling.restore()
        val times = List(6) { round ->
            val late = planned(AlertSchedule.FIXED_TIME_LATE).single()
            clock.time += next(AlertSchedule.FIXED_TIME_LATE)
            driver.setInitialDelayMet(late.id)
            waitFor("the next one") { planned(AlertSchedule.FIXED_TIME_LATE).let { it.size == 1 && it.single().id != late.id } }
            driver.setAllConstraintsMet(planned(AlertSchedule.FIXED_TIME).single().id)
            waitFor("check $round") { alerts.checks.size == round + 1 && planned(AlertSchedule.FIXED_TIME).isEmpty() }
            clock.time.toString()
        }
        assertEquals(sixTimes, times)
        assertTrue(alerts.checks.all { it == CheckReason.FixedTime })
    }

    @Test
    fun `every 15 minutes means every 15 minutes`() = test {
        settings.setInterval(CheckInterval.Minutes15)
        polling.restore()
        val times = List(8) { round ->
            val id = planned(AlertSchedule.PERIODIC).single().id
            clock.time += next(AlertSchedule.PERIODIC)
            driver.setPeriodDelayMet(id)
            driver.setAllConstraintsMet(id)
            waitFor("check $round") {
                val waits = planned(AlertSchedule.PERIODIC).single().state == WorkInfo.State.ENQUEUED
                alerts.checks.size == round + 1 && waits && next(AlertSchedule.PERIODIC) > Duration.ZERO
            }
            clock.time
        }
        assertEquals(List(7) { minutes(15) }, times.zipWithNext { a, b -> Duration.between(a, b) })
        assertTrue(alerts.checks.all { it == CheckReason.Periodic })
    }

    @Test
    fun `on a quiet phone a check is at most a quarter late`() = test {
        for (interval in CheckInterval.entries) {
            settings.setInterval(interval)
            polling.check(CheckReason.AppOpened)
            val timer = next(AlertSchedule.TIMER).toMillis()
            val check = next(AlertSchedule.PERIODIC).toMillis()
            assertEquals(interval.duration.toMillis(), check)
            // Android is late by up to 75 % of the time from which it has set its timer. It sets it now, and when it goes off.
            val both = timer * 1.75
            val oneByOne = timer + (check - timer) * 1.75
            assertTrue("$interval: $both, $oneByOne", maxOf(both, oneByOne) <= check * 1.25)
        }
    }

    @Test
    fun `the timer before a check asks nobody, and the next check has one again`() = test {
        polling.check(CheckReason.AppOpened)
        clock.time += next(AlertSchedule.TIMER)
        driver.setInitialDelayMet(planned(AlertSchedule.TIMER).single().id)
        waitFor("the timer") { planned(AlertSchedule.TIMER).isEmpty() }
        assertEquals(listOf(CheckReason.AppOpened), alerts.checks)
        val id = planned(AlertSchedule.PERIODIC).single().id
        clock.time += next(AlertSchedule.PERIODIC)
        driver.setPeriodDelayMet(id)
        driver.setAllConstraintsMet(id)
        waitFor("the check") { alerts.checks.size == 2 && planned(AlertSchedule.TIMER).size == 1 }
        assertEquals(minutes(21), next(AlertSchedule.TIMER))
    }

    @Test
    fun `a check for another reason moves the next one`() = test {
        polling.check(CheckReason.AppOpened)
        assertEquals(minutes(30), next(AlertSchedule.PERIODIC))
        clock.time += minutes(20)
        polling.check(CheckReason.WidgetRefresh)
        assertEquals(minutes(30), next(AlertSchedule.PERIODIC))
        // Without an answer the old plan stays.
        clock.time += minutes(20)
        alerts.outcome = CheckOutcome.Failed(AlertFailure.NoConnection)
        polling.check(CheckReason.AppOpened)
        assertEquals(minutes(10), next(AlertSchedule.PERIODIC))
    }

    @Test
    fun `right after a successful check no other one follows in the background`() = test {
        polling.check(CheckReason.AppOpened)
        clock.time += Duration.ofSeconds(3)
        val expired = alerts.expired
        assertEquals(CheckOutcome.Unchanged, polling.check(CheckReason.Periodic))
        polling.check(CheckReason.WidgetRefresh)
        assertEquals(listOf(CheckReason.AppOpened), alerts.checks)
        assertEquals("the rest is done all the same", expired + 2, alerts.expired)
        assertEquals(minutes(30), next(AlertSchedule.PERIODIC))
        clock.time += minutes(1)
        polling.check(CheckReason.Periodic)
        assertEquals(listOf(CheckReason.AppOpened, CheckReason.Periodic), alerts.checks)
    }

    @Test
    fun `a fixed time and the user always get their check`() = test {
        val always = CheckReason.entries - CheckReason.Periodic - CheckReason.WidgetRefresh
        polling.check(CheckReason.Periodic)
        always.forEach { polling.check(it) }
        assertEquals(listOf(CheckReason.Periodic) + always, alerts.checks)
    }

    @Test
    fun `after a check without an answer the next one counts`() = test {
        alerts.outcome = CheckOutcome.Failed(AlertFailure.NoConnection)
        repeat(2) { polling.check(CheckReason.Periodic) }
        alerts.outcome = CheckOutcome.Unchanged
        polling.check(CheckReason.Periodic)
        assertEquals(3, alerts.checks.size)
        // The clock was set back.
        clock.time -= minutes(60)
        polling.check(CheckReason.Periodic)
        assertEquals(4, alerts.checks.size)
    }

    @Test
    fun `a fixed time and a periodic check at the same second are one`() = test {
        val answer = CompletableDeferred<Unit>()
        alerts.whileChecking = { answer.await() }
        val fixed = scope.launch { polling.check(CheckReason.FixedTime) }
        waitFor("the first check") { alerts.checks.size == 1 }
        val periodic = scope.launch { polling.check(CheckReason.Periodic) }
        delay(200)
        answer.complete(Unit)
        fixed.join()
        periodic.join()
        assertEquals(listOf(CheckReason.FixedTime), alerts.checks)
        assertEquals(minutes(30), next(AlertSchedule.PERIODIC))
    }

    @Test
    fun `while an orange or red alert is in force it looks every 15 minutes`() = test {
        settings.setInterval(CheckInterval.Minutes60)
        polling.check(CheckReason.AppOpened)
        assertEquals(minutes(60), next(AlertSchedule.PERIODIC))
        alerts.serious = true
        polling.check(CheckReason.Periodic)
        assertEquals(minutes(15), next(AlertSchedule.PERIODIC))
        alerts.serious = false
        polling.check(CheckReason.Periodic)
        assertEquals(minutes(60), next(AlertSchedule.PERIODIC))
    }

    @Test
    fun `without any place with alerts nothing is planned`() = test {
        polling.check(CheckReason.AppOpened)
        alerts.isNeeded.value = false
        polling.check(CheckReason.PlacesChanged)
        assertEquals(emptyMap<String, Int>(), works.associateWith { planned(it).size }.filterValues { it > 0 })
        assertEquals(emptyList<String>(), alarmTimes())
        polling.restore()
        assertEquals(emptyList<String>(), alarmTimes())
    }

    @Test
    fun `after its end an alert goes away, also without a network`() = test {
        alerts.end = clock.time + minutes(10)
        alerts.owe(alert(), AlertAction.New)
        polling.check(CheckReason.Periodic)
        assertEquals("one minute later", minutes(11), next(AlertSchedule.END))
        assertEquals(NetworkType.NOT_REQUIRED, planned(AlertSchedule.END).single().constraints.requiredNetworkType)
        val before = alerts.expired
        alerts.outcome = CheckOutcome.Failed(AlertFailure.NoConnection)
        alerts.owe(alert(), AlertAction.Over)
        alerts.end = null
        clock.time += minutes(11)
        driver.setInitialDelayMet(planned(AlertSchedule.END).single().id)
        waitFor("the end") { alerts.expired == before + 1 && alerts.owed.isEmpty() && planned(AlertSchedule.END).isEmpty() }
    }

    @Test
    fun `the end of the next alert is planned by the work of the last one`() = test {
        alerts.end = clock.time + minutes(10)
        polling.restore()
        val first = planned(AlertSchedule.END).single().id
        clock.time += minutes(11)
        alerts.end = clock.time + minutes(60)
        driver.setInitialDelayMet(first)
        waitFor("the next end") { planned(AlertSchedule.END).let { it.size == 1 && it.single().id != first } }
        assertEquals(minutes(61), next(AlertSchedule.END))
    }

    @Test
    fun `a failed check is repeated a few times, and never counts as a failed work`() = test {
        suspend fun run(attempt: Int) = TestListenableWorkerBuilder<AlertWorker>(
            context, inputData = workDataOf(AlertWorker.REASON to CheckReason.FixedTime.name), runAttemptCount = attempt,
        ).setWorkerFactory(factory).build().doWork()
        for (failure in listOf(AlertFailure.NoConnection, AlertFailure.SourceError)) {
            alerts.outcome = CheckOutcome.Failed(failure)
            assertEquals(List(3) { ListenableWorker.Result.retry() } + ListenableWorker.Result.success(), List(4) { run(it) })
        }
        // Waiting a minute does not help here.
        for (failure in listOf(AlertFailure.Paused, AlertFailure.UnreadableAnswer, AlertFailure.TooOld, AlertFailure.KeyRefused)) {
            alerts.outcome = CheckOutcome.Failed(failure)
            assertEquals("$failure", ListenableWorker.Result.success(), run(0))
        }
    }

    @Test
    fun `the clock was set back`() = test {
        alerts.owe(alert(), AlertAction.New)
        polling.check(CheckReason.AppOpened)
        clock.time -= Duration.ofHours(18)
        polling.onClockChanged()
        val shown = context.getSystemService(NotificationManager::class.java).activeNotifications.single().notification
        assertEquals("Android counts the time from now on", Duration.between(clock.time, alert().end).toMillis(), shown.timeoutAfter)
        assertEquals(minutes(30), next(AlertSchedule.PERIODIC))
        assertEquals("2026-12-22T21:05:00Z", alarmTimes().first())
    }

    @Test
    fun `a change of the settings or of the places leads to a check at once`() = test {
        polling.start()
        polling.start()
        waitFor("the plan") { planned(AlertSchedule.PERIODIC).size == 1 }
        // Nothing has changed yet.
        assertEquals(emptyList<CheckReason>(), alerts.checks)
        settings.setMinimumLevel(AlertLevel.Yellow)
        waitFor("the first check") { alerts.checks.size == 1 }
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
        waitFor("the second check") { alerts.checks.size == 2 }
        assertEquals(List(2) { CheckReason.PlacesChanged }, alerts.checks)
    }

    @Test
    fun `the notification of a deleted place goes away also during a check`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
        val saved = places.add(finder.known("Tokyo", Locale.ENGLISH).first()) as AddResult.Added
        alerts.owe(alert(), AlertAction.New)
        polling.start()
        val manager = context.getSystemService(NotificationManager::class.java)
        waitFor("the notification") { manager.activeNotifications.size == 1 }
        waitFor("the plan") { planned(AlertSchedule.PERIODIC).size == 1 }
        val answer = CompletableDeferred<Unit>()
        alerts.whileChecking = { answer.await() }
        settings.setMinimumLevel(AlertLevel.Yellow)
        waitFor("the check") { alerts.checks.size == 1 }

        alerts.forget(alert())
        places.remove(saved.id)
        waitFor("the end of the notification") { manager.activeNotifications.isEmpty() }
        assertEquals(1, alerts.checks.size)
        answer.complete(Unit)
        waitFor("the next check") { alerts.checks.size == 2 }
    }

    @Test
    fun `what one source says is shown while another one is still asked`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Widget, background = false)
        val other = CompletableDeferred<Unit>()
        alerts.whileChecking = { onSaved ->
            alerts.owe(alert(), AlertAction.New)
            onSaved()
            other.await()
        }
        val check = CoroutineScope(Dispatchers.Default).launch { polling.check(CheckReason.Periodic) }
        val manager = context.getSystemService(NotificationManager::class.java)
        waitFor("the notification") { manager.activeNotifications.size == 1 }
        assertTrue(check.isActive)
        other.complete(Unit)
        check.join()
    }

    @Test
    fun `a test is as serious as the user wants to hear`() = test {
        polling.sendTest()
        assertEquals(AlertLevel.Orange to true, alerts.test)
        settings.setMinimumLevel(AlertLevel.Red)
        polling.sendTest()
        assertEquals(AlertLevel.Red to true, alerts.test)
        settings.setMinimumLevel(AlertLevel.Yellow)
        polling.sendTest()
        assertEquals(AlertLevel.Orange to true, alerts.test)
    }

    @Test
    fun `a test ends by itself also when alerts are switched off`() = test {
        alerts.isNeeded.value = false
        alerts.end = clock.time + minutes(10)
        polling.sendTest()
        assertEquals(minutes(11), next(AlertSchedule.END))
        assertEquals(0, planned(AlertSchedule.PERIODIC).size)
    }
}
