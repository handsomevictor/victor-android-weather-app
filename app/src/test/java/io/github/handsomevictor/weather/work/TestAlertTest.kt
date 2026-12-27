package io.github.handsomevictor.weather.work

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.OfficialAlertsTestBase
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.guard.end
import io.github.handsomevictor.weather.notify.AlertNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** The test alert on the whole way, from the settings of the user to the notifications of the phone. It behaves like a real one. */
@RunWith(RobolectricTestRunner::class)
class TestAlertTest : OfficialAlertsTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val polling by lazy {
        val schedule = AlertSchedule(context, WorkManager.getInstance(context), clock)
        AlertPolling(alerts, alertSettings, places, AlertNotifier(context, alerts, clock), schedule, clock, scope)
    }
    private lateinit var bastia: Place
    private lateinit var nimes: Place

    @Before
    fun startWork() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    @After
    fun stop() = end(scope)

    /** As in "Test: Orange alert · Strong wind, Bastia". */
    private fun titles(): Set<String> = manager.activeNotifications.map { it.notification }
        .filter { it.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.map { it.extras }
        .map { "${it.getCharSequence(Notification.EXTRA_TITLE)}, ${it.getCharSequence(Notification.EXTRA_TEXT)}".substringBefore(" · until") }
        .toSet()

    private suspend fun waitFor(expected: Set<String>) {
        val end = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (titles() != expected && System.nanoTime() < end) delay(10)
        assertEquals(expected, titles())
    }

    private val testAlert = "Test: Orange alert · Strong wind, Bastia"
    private val rain = "Red alert · Heavy rain, Bastia"
    private val flood = "Orange alert · Flood, Nîmes"

    /** Two places, each with a real alert, and the test at the first one. */
    private suspend fun begin(isOn: Boolean = true) {
        bastia = add("Bastia", "42.70,9.45")
        nimes = add("Nîmes", "43.84,4.36")
        alertSettings.setOn(isOn)
        servers.archive.publish("2026/10/20/140145", map = "2026-10-20_1401", texts = "2026-10-20_1401")
        at("2026-10-20T14:05:00Z")
        polling.check(CheckReason.AppOpened)
        polling.start()
        polling.sendTest()
        waitFor(setOf(testAlert) + if (isOn) setOf(rain, flood) else emptySet())
    }

    @Test
    fun `it goes away together with the others when alerts are switched off`() = test {
        begin()
        alertSettings.setOn(false)
        waitFor(emptySet())
        // It is over. So it does not come back with them.
        alertSettings.setOn(true)
        waitFor(setOf(rain, flood))
    }

    @Test
    fun `it goes away with its place, also when there is another one`() = test {
        begin()
        places.remove(bastia.id)
        waitFor(setOf(flood))
    }

    @Test
    fun `it goes away when its place is switched off`() = test {
        begin()
        alertSettings.setOn(bastia, false)
        waitFor(setOf(flood))
    }

    @Test
    fun `it stays when something else changes`() = test {
        begin()
        alertSettings.setMinimumLevel(AlertLevel.Red)
        waitFor(setOf(testAlert, rain))
        places.remove(nimes.id)
        polling.check(CheckReason.PlacesChanged)
        assertEquals(setOf(testAlert, rain), titles())
    }

    @Test
    fun `with alerts switched off it can still be sent, and only goes with its place`() = test {
        begin(isOn = false)
        alertSettings.setOn(nimes, false)
        alertSettings.setMinimumLevel(AlertLevel.Yellow)
        polling.check(CheckReason.PlacesChanged)
        assertEquals(setOf(testAlert), titles())
        places.remove(bastia.id)
        waitFor(emptySet())
        assertEquals(listOf(nimes), places.all.first())
    }
}
