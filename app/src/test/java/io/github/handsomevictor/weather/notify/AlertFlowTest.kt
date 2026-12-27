package io.github.handsomevictor.weather.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.data.remote.cap.infoText
import io.github.handsomevictor.weather.data.remote.cap.messageText
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.OfficialAlertsTestBase
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.fixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** From the bulletins of Météo-France to what the phone shows, with nothing left out in between. */
@RunWith(RobolectricTestRunner::class)
class AlertFlowTest : OfficialAlertsTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** What was there after the last [step], by its tag. */
    private var before = emptyMap<String, Notification>()

    private fun shownNow(): List<StatusBarNotification> =
        manager.activeNotifications.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.sortedBy { it.tag }

    private fun lines() = shownNow().map { it.notification }
        .map { "${it.channelId}: ${it.extras.getCharSequence(Notification.EXTRA_TITLE)}" }

    /** A check after a restart of the app, as the worker does it. Returns what the user hears. */
    private suspend fun step(time: String, isExpiry: Boolean = false): List<String> {
        restart()
        at(time)
        val notifier = AlertNotifier(context, alerts, clock)
        notifier.post()
        if (!isExpiry) assertTrue(alerts.check(CheckReason.Periodic) !is CheckOutcome.Failed)
        alerts.expire()
        notifier.post()
        val now = shownNow().associate { it.tag to it.notification }
        val heard = now.filter { (tag, it) -> it !== before[tag] && it.groupAlertBehavior == Notification.GROUP_ALERT_ALL }
        before = now
        return heard.keys.sorted()
    }

    @Test
    fun `new, raised, lowered, over, as Météo-France publishes it`() = test {
        add("Bastia", "42.70,9.45")
        add("Nîmes", "43.84,4.36")
        alertSettings.setOn(true)
        val (rain, flood) = "meteofrance|2B|Rain" to "meteofrance|30|Flood"

        // Made up: four hours before the first real bulletin the rain is still orange.
        servers.archive.files["2026/10/20/100145/CDP_CARTE_EXTERNE.json"] =
            fixture("vigilance/map_2026-10-20_1401.json").replace("color_id\":4", "color_id\":3").replace("T14:01:48Z", "T10:01:48Z")
        assertEquals(listOf(rain, flood), step("2026-10-20T10:05:00Z"))
        assertEquals(listOf("alerts.orange: Orange alert · Heavy rain", "alerts.orange: Orange alert · Flood"), lines())
        val ids = shownNow().map { it.tag to it.id }
        assertEquals(emptyList<String>(), step("2026-10-20T10:35:00Z"))

        servers.archive.publish("2026/10/20/140145", map = "2026-10-20_1401", texts = "2026-10-20_1401")
        assertEquals("only the one that is worse now", listOf(rain), step("2026-10-20T14:05:00Z"))
        assertEquals(listOf("alerts.red: Red alert · Heavy rain", "alerts.orange: Orange alert · Flood"), lines())
        assertEquals(ids, shownNow().map { it.tag to it.id })

        servers.archive.publish("2026/10/20/170850", map = "2026-10-20_1708", texts = "2026-10-20_1708")
        assertEquals(emptyList<String>(), step("2026-10-20T17:12:00Z"))
        assertEquals("alerts.orange: Orange alert · Heavy rain", lines().first())

        servers.archive.publish("2026/10/20/200110", map = "2026-10-20_2001")
        assertEquals(emptyList<String>(), step("2026-10-20T20:05:00Z"))
        assertEquals("alerts.yellow: Yellow alert · Heavy rain", lines().first())
        assertEquals(ids, shownNow().map { it.tag to it.id })

        // The rain ends by itself. The flood ends because the next bulletin says so.
        assertEquals(emptyList<String>(), step("2026-10-21T04:00:00Z", isExpiry = true))
        assertEquals(listOf("alerts.orange: Orange alert · Flood"), lines())
        val green = fixture("vigilance/map_2026-10-20_1401.json").replace(Regex("""color_id":\d"""), "color_id\":1")
        servers.archive.files["2026/10/21/140145/CDP_CARTE_EXTERNE.json"] =
            green.replace("2026-10-21T", "2026-10-22T").replace("2026-10-20T", "2026-10-21T")
        assertEquals(emptyList<String>(), step("2026-10-21T14:05:00Z"))
        assertEquals("also no summary without its alerts", emptyList<Any>(), manager.activeNotifications.toList())
    }

    private fun texts() = shownNow().map { it.notification.extras }
        .map { "${it.getCharSequence(Notification.EXTRA_TITLE)} · ${it.getCharSequence(Notification.EXTRA_TEXT)}" }

    /** The first real bulletin has red until 18:00 (UTC), orange until 22:00 and yellow until 01:00. */
    @Test
    fun `the time in the notification follows the level, without a second sound`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        servers.archive.publish("2026/10/20/140145", map = "2026-10-20_1401", texts = "2026-10-20_1401")
        assertEquals(listOf("meteofrance|2B|Rain"), step("2026-10-20T14:05:00Z"))
        assertEquals(listOf("Red alert · Heavy rain · Bastia · until 20:00"), texts())
        for ((end, text) in listOf(
            "2026-10-20T18:00:00Z" to "Orange alert · Heavy rain · Bastia · until Oct 21 00:00",
            "2026-10-20T22:00:00Z" to "Yellow alert · Heavy rain · Bastia · until 03:00",
        )) {
            assertEquals("the app looks again when the level is over", end, alerts.nextEnd().toString())
            assertEquals(emptyList<String>(), step(end, isExpiry = true))
            assertEquals(listOf(text), texts())
            assertEquals(emptyList<String>(), step(end.replace(":00:00Z", ":20:00Z")))
        }
        assertEquals("2026-10-21T01:00:00Z", alerts.nextEnd().toString())
    }

    /** As once in Athens. */
    @Test
    fun `a lower level after a pause changes the time, without a second sound`() = test {
        add("Niagara Falls", "43.08,-79.07", "US")
        alertSettings.setOn(true)
        fun rain(severity: String, onset: String, expires: String) =
            infoText("Heavy Rain Warning", severity = severity, onset = "2026-12-${onset}:00-00:00", expires = "2026-12-${expires}:00-00:00")
        servers.messages["a"] = messageText(rain("Severe", "23T12:00", "23T22:00"), id = "a")
        servers.messages["b"] = messageText(rain("Moderate", "24T16:00", "24T22:00"), id = "b")
        assertEquals(1, step("2026-12-23T12:10:00Z").size)
        assertEquals(listOf("Orange alert · Heavy rain · Niagara Falls · until 23:00 · Best effort"), texts())
        assertEquals("2026-12-23T22:00:00Z", alerts.nextEnd().toString())
        assertEquals(emptyList<String>(), step("2026-12-23T22:00:00Z", isExpiry = true))
        assertEquals(listOf("Yellow alert · Heavy rain · Niagara Falls · Dec 24 17:00 – 23:00 · Best effort"), texts())
        assertEquals(emptyList<String>(), step("2026-12-24T16:05:00Z"))
        assertEquals("Yellow", shownNow().single().notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString().substringBefore(' '))
        assertEquals(emptyList<String>(), step("2026-12-24T22:00:00Z", isExpiry = true))
        assertEquals(emptyList<String>(), texts())
    }

    @Test
    fun `another source takes over without a second notification`() = test {
        add("Bordeaux", "44.84,-0.58")
        alertSettings.setOn(true)
        alertSettings.setMinimumLevel(AlertLevel.Yellow)
        servers.archive.publish("2026/12/23/150007", map = "2026-12-23_1500")
        for (name in listOf("floods_today", "floods_tomorrow")) servers.messages[name] = fixture("cap/france_$name.xml")
        assertEquals(listOf("meteofrance|33|Flood"), step("2026-12-23T15:06:00Z"))

        servers.archive.isStoreBroken = true
        servers.archive.isPageBroken = true
        assertEquals(emptyList<String>(), step("2026-12-23T15:36:00Z"))
        assertEquals(listOf("alerts.yellow: Yellow alert · Flood"), lines())
        servers.archive.isStoreBroken = false
        assertEquals(emptyList<String>(), step("2026-12-23T16:06:00Z"))
        assertEquals(listOf("alerts.yellow: Yellow alert · Flood"), lines())
    }

    @Test
    fun `a deleted place takes its notification with it, and an undo brings it back without a sound`() = test {
        val bastia = add("Bastia", "42.70,9.45")
        val nimes = add("Nîmes", "43.84,4.36")
        add("Alès", "44.13,4.08")
        alertSettings.setOn(true)
        servers.archive.publish("2026/10/20/140145", map = "2026-10-20_1401", texts = "2026-10-20_1401")
        assertEquals(listOf("meteofrance|2B|Rain", "meteofrance|30|Flood"), step("2026-10-20T14:05:00Z"))
        val notifier = AlertNotifier(context, alerts, clock)
        fun texts() = shownNow().map { it.notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString().substringBefore(" ·") }
        fun sounds() = shownNow().map { it.notification }
            .count { it !in before.values && it.groupAlertBehavior == Notification.GROUP_ALERT_ALL }
        assertEquals(listOf("Bastia", "Nîmes, Alès"), texts())

        // The way that the app takes after every change of the places.
        val removed = listOf(bastia, nimes).map { checkNotNull(places.remove(it.id)) }
        assertEquals(listOf("meteofrance|30|Flood"), database.alerts().alerts().map { it.id })
        alerts.expire()
        notifier.post()
        assertEquals(listOf("Alès"), texts())
        assertTrue("no name stays", database.alerts().alerts().none { "Nîmes" in it.toString() })

        removed.forEach { places.restore(it) }
        alerts.expire()
        notifier.post()
        assertEquals(listOf("Bastia", "Nîmes, Alès"), texts())
        assertEquals(0, sounds())
        assertEquals(emptyList<Any>(), alerts.pending())
    }

    @Test
    fun `an alert from weeks ago does not look older than Android allows`() = test {
        add("Bastia", "42.70,9.45")
        alertSettings.setOn(true)
        servers.archive.files["2026/10/20/140145/CDP_CARTE_EXTERNE.json"] =
            fixture("vigilance/map_2026-10-20_1401.json").replace("\"2026-10-20T14:01:48Z\"", "\"2026-10-01T14:01:48Z\"")
        restart()
        at("2026-10-20T14:05:00Z")
        alerts.check(CheckReason.Periodic)
        AlertNotifier(context, alerts, clock).post()
        assertEquals(clock.time.minusSeconds(7 * 86_400).toEpochMilli(), shownNow().single().notification.`when`)
    }
}
