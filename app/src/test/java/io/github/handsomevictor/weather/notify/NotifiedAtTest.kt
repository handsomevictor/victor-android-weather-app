package io.github.handsomevictor.weather.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.OfficialAlertsTestBase
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.fixture
import kotlinx.coroutines.flow.first
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The page of the diagnostics says when a notification went out. It must be what the user has seen, whatever came first. */
@RunWith(RobolectricTestRunner::class)
class NotifiedAtTest : OfficialAlertsTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val rain = "meteofrance|2B|Rain"

    private fun titles() = manager.activeNotifications.filter { it.tag == rain }
        .map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    /** What the app does after a check, and after a change of the settings. */
    private suspend fun put(time: String) {
        at(time)
        alerts.expire()
        AlertNotifier(context, alerts, clock).post()
    }

    private suspend fun check(time: String, reason: CheckReason = CheckReason.AppOpened) {
        at(time)
        alerts.check(reason)
        put(time)
    }

    private fun publish(time: String, change: (String) -> String = { it }) {
        servers.archive.files["2026/10/20/${time.replace(":", "")}45/CDP_CARTE_EXTERNE.json"] =
            change(fixture("vigilance/map_2026-10-20_1401.json").replace("T14:01:48Z", "T$time:48Z"))
    }

    private val lower = { map: String -> map.replace("color_id\":4", "color_id\":2").replace("color_id\":3", "color_id\":2") }
    private val orange = { map: String -> map.replace("color_id\":4", "color_id\":3") }

    /** What the log says about the rain, the newest first, as in "New Red 14:07:30". */
    private suspend fun lines(): List<String> = database.alerts().detectionsOf(rain).map {
        val time = it.notifiedAt?.let(Instant::ofEpochSecond)?.toString()?.substringAfter('T')?.removeSuffix("Z")
        "${it.action} ${it.level} ${time ?: "-"}"
    }

    private suspend fun log(): List<Long?> = database.alerts().observeLog(9).first().map { it.notifiedAt }

    @Test
    fun `a place first, and the switch later`() = test {
        add("Bastia", "42.70,9.45")
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        assertEquals(listOf("New Red -"), lines())
        alertSettings.setOn(true)
        put("2026-10-20T14:07:30Z")
        assertEquals(listOf("Red alert · Heavy rain"), titles())
        assertEquals(listOf("New Red 14:07:30"), lines())
        assertEquals("also in the log", listOf(clock.time.epochSecond), log())

        // It goes and comes back without a sound. The first time counts.
        alertSettings.setOn(false)
        put("2026-10-20T14:20:00Z")
        assertEquals(emptyList<String>(), titles())
        alertSettings.setOn(true)
        put("2026-10-20T14:30:00Z")
        assertEquals(listOf("Red alert · Heavy rain"), titles())
        assertEquals(listOf("New Red 14:07:30"), lines())
    }

    @Test
    fun `the switch first, and a place later`() = test {
        alertSettings.setOn(true)
        add("Bastia", "42.70,9.45")
        publish("14:01")
        check("2026-10-20T14:05:00Z", CheckReason.PlacesChanged)
        assertEquals(listOf("New Red 14:05:00"), lines())
        check("2026-10-20T14:35:00Z")
        assertEquals(listOf("New Red 14:05:00"), lines())
        assertEquals(listOf(null, clock.time.epochSecond - 1800), log())
    }

    @Test
    fun `a lower minimum, and a place that was switched off`() = test {
        val bastia = add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        publish("14:01", lower)
        check("2026-10-20T14:05:00Z")
        assertEquals(listOf("New Yellow -"), lines())
        alertSettings.setOn(bastia, false)
        alertSettings.setMinimumLevel(AlertLevel.Yellow)
        put("2026-10-20T14:06:00Z")
        assertEquals("the place is off", listOf("New Yellow -"), lines())
        alertSettings.setOn(bastia, true)
        put("2026-10-20T14:07:00Z")
        assertEquals(listOf("Yellow alert · Heavy rain"), titles())
        assertEquals(listOf("New Yellow 14:07:00"), lines())
    }

    @Test
    fun `what the user did not want to know was not notified`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        publish("10:01", lower)
        check("2026-10-20T10:05:00Z")
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        assertEquals(listOf("Raised Red 14:05:00", "New Yellow -"), lines())
    }

    @Test
    fun `one notification tells everything that has happened until then`() = test {
        add("Bastia", "42.70,9.45")
        publish("10:01", orange)
        check("2026-10-20T10:05:00Z")
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        assertEquals(listOf("Raised Red -", "New Orange -"), lines())
        alertSettings.setOn(true)
        put("2026-10-20T14:07:00Z")
        assertEquals(listOf("Raised Red 14:07:00", "New Orange 14:07:00"), lines())
    }

    @Test
    fun `nothing is written while the phone does not take it`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        shadowOf(manager).setNotificationsEnabled(false)
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        assertEquals(listOf("New Red -"), lines())
        shadowOf(manager).setNotificationsEnabled(true)
        put("2026-10-20T14:06:00Z")
        assertEquals(listOf("New Red 14:06:00"), lines())
    }

    @Test
    fun `a change that the phone does not show was not notified`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        manager.cancelAll()
        publish("16:01", orange)
        check("2026-10-20T16:05:00Z")
        assertEquals("the user has removed it", emptyList<String>(), titles())
        assertEquals(listOf("Changed Orange -", "New Red 14:05:00"), lines())
        assertEquals(emptyList<Any>(), alerts.pending())

        // Off and on: now the phone shows it again, for the first time with this change.
        alertSettings.setOn(false)
        put("2026-10-20T16:10:00Z")
        alertSettings.setOn(true)
        put("2026-10-20T16:11:00Z")
        assertEquals(listOf("Orange alert · Heavy rain"), titles())
        assertEquals(listOf("Changed Orange 16:11:00", "New Red 14:05:00"), lines())
    }

    @Test
    fun `an end is no notification`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        publish("16:01") { it.replace(Regex("""color_id":\d"""), "color_id\":1") }
        check("2026-10-20T16:05:00Z")
        assertEquals(emptyList<String>(), titles())
        assertEquals(listOf("Over Red -", "New Red 14:05:00"), lines())
    }

    @Test
    fun `a channel that the user has switched off gets nothing`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        put("2026-10-20T14:00:00Z")
        val red = manager.getNotificationChannel("alerts.red")
        red.importance = NotificationManager.IMPORTANCE_NONE
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        assertEquals(setOf(AlertChannel.Red), AlertChannel.blocked(context))
        assertEquals(emptyList<String>(), titles())
        assertEquals(listOf("New Red -"), lines())
        red.importance = NotificationManager.IMPORTANCE_HIGH
        put("2026-10-20T14:10:00Z")
        assertEquals(listOf("Red alert · Heavy rain"), titles())
        assertEquals(listOf("New Red 14:10:00"), lines())
    }

    @Test
    fun `what a switched off channel would have to change goes away, because it is wrong now`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        publish("14:01")
        check("2026-10-20T14:05:00Z")
        manager.getNotificationChannel("alerts.yellow").importance = NotificationManager.IMPORTANCE_NONE
        publish("16:01", lower)
        check("2026-10-20T16:05:00Z")
        assertEquals("not red any more", emptyList<String>(), titles())
        assertEquals(listOf("Changed Yellow -", "New Red 14:05:00"), lines())
        // It is heard when it rises again.
        publish("18:01", orange)
        check("2026-10-20T18:05:00Z")
        assertEquals(listOf("Orange alert · Heavy rain"), titles())
        assertEquals("Raised Orange 18:05:00", lines().first())
    }
}
