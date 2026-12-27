package io.github.handsomevictor.weather.notify

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.FakeAlerts
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.beijing
import io.github.handsomevictor.weather.core.AppLanguage
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.withPeriods
import io.github.handsomevictor.weather.paris
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** The table of docs/06-notifications.md, up to what the phone shows. */
@RunWith(RobolectricTestRunner::class)
class AlertNotifierTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alerts = FakeAlerts()
    private val now = Instant.parse("2026-12-23T15:05:00Z")
    private var notifier = newNotifier()

    /** Another one is like the app after a restart. */
    private fun newNotifier(now: Instant = this.now) = AlertNotifier(context, alerts, Clock.fixed(now, ZoneOffset.UTC))

    private fun post() = runBlocking { notifier.post() }
    private fun shown(): List<StatusBarNotification> = manager.activeNotifications.sortedBy { it.tag }
    private fun single(): Notification = shown().single().notification
    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private val Notification.longText get() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
    private val Notification.isSilent
        get() = flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
    private val Notification.isSummary get() = flags and Notification.FLAG_GROUP_SUMMARY != 0

    @Test
    fun `new, raised, lowered, over`() {
        alerts.owe(alert(AlertLevel.Orange), AlertAction.New)
        post()
        val id = shown().single().let { it.tag to it.id }
        assertEquals("Orange alert · Strong wind", single().title)
        assertEquals("Paris · until Dec 24 06:00", single().text)
        assertEquals("Paris · until Dec 24 06:00\nVent violent sur Paris.", single().longText)
        assertEquals("alerts.orange" to false, single().channelId to single().isSilent)

        alerts.owe(alert(AlertLevel.Red), AlertAction.Raised)
        post()
        assertEquals(id, shown().single().let { it.tag to it.id })
        assertEquals("Red alert · Strong wind", single().title)
        assertEquals("alerts.red" to false, single().channelId to single().isSilent)

        alerts.owe(alert(AlertLevel.Yellow, end = Instant.parse("2026-12-23T20:00:00Z")), AlertAction.Changed)
        post()
        assertEquals(id, shown().single().let { it.tag to it.id })
        assertEquals("Yellow alert · Strong wind" to "Paris · until 21:00", single().title to single().text)
        assertTrue(single().isSilent)

        alerts.owe(alert(AlertLevel.Yellow), AlertAction.Over)
        post()
        assertEquals(emptyList<Any>(), shown())
        assertEquals(emptyList<Any>(), alerts.owed)
    }

    @Test
    fun `without a change nothing is posted again`() {
        alerts.owe(alert(), AlertAction.New)
        post()
        manager.cancelAll()
        repeat(3) { post() }
        assertEquals("the user has removed it", emptyList<Any>(), shown())
    }

    @Test
    fun `an app that is killed after showing it does not make a second sound`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.diesBeforeConfirming = true
        assertThrows(IllegalStateException::class.java) { post() }
        val before = single()

        alerts.diesBeforeConfirming = false
        notifier = newNotifier()
        post()
        assertTrue("it was not posted again", before === single())
        assertEquals(emptyList<Any>(), alerts.owed)

        // A real change of the same alert still arrives.
        alerts.owe(alert(AlertLevel.Red), AlertAction.Raised)
        post()
        assertEquals("Red alert · Strong wind", single().title)
    }

    @Test
    fun `a sound that was heard before the app was killed is not repeated when the alert has changed since`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.diesBeforeConfirming = true
        assertThrows(IllegalStateException::class.java) { post() }
        val heard = alerts.owed.single().revision

        alerts.diesBeforeConfirming = false
        notifier = newNotifier()
        alerts.owe(alert(end = now.plusSeconds(3600)), AlertAction.New, soundsSince = heard)
        post()
        assertEquals("Paris · until 17:05" to true, single().text to single().isSilent)
        // The user has not heard this one.
        alerts.owe(alert(AlertLevel.Red), AlertAction.Raised)
        post()
        assertEquals("Red alert · Strong wind" to false, single().title to single().isSilent)
    }

    @Test
    fun `two positions in the same town are one name`() {
        alerts.owe(alert(), AlertAction.New, paris, paris.copy(id = 7, isCurrentLocation = false))
        post()
        assertEquals("Paris · until Dec 24 06:00", single().text)
    }

    @Test
    fun `a change is silent, and does not bring back what the user has removed`() {
        alerts.owe(alert(), AlertAction.New)
        post()
        manager.cancelAll()
        alerts.owe(alert(end = now.plusSeconds(3600)), AlertAction.Changed)
        post()
        assertEquals(emptyList<Any>(), shown())
        assertEquals("done all the same", emptyList<Any>(), alerts.owed)
        // A higher level is something that the user has not seen.
        alerts.owe(alert(AlertLevel.Red), AlertAction.Raised)
        post()
        assertEquals("Red alert · Strong wind", single().title)
    }

    @Test
    fun `it comes back silently when the user wants to see it again`() {
        alerts.owe(alert(), AlertAction.Back)
        post()
        assertEquals("Orange alert · Strong wind" to true, single().title to single().isSilent)
        assertEquals(emptyList<Any>(), alerts.owed)
    }

    @Test
    fun `it goes away with its place and comes back silently with it`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.owe(alert(phenomenon = Phenomenon.Rain), AlertAction.New)
        post()
        val restore = alerts.forget(alert())
        post()
        assertEquals(listOf(alert(phenomenon = Phenomenon.Rain).id), shown().filterNot { it.notification.isSummary }.map { it.tag })
        restore()
        post()
        val back = shown().single { it.tag == alert().id }.notification
        assertEquals("Orange alert · Strong wind" to true, back.title to back.isSilent)
        assertEquals(emptyList<Any>(), alerts.owed)
    }

    @Test
    fun `an undo brings back neither a sound nor what the user has removed`() {
        // The app could not write down that it was heard.
        alerts.owe(alert(), AlertAction.New)
        alerts.diesBeforeConfirming = true
        assertThrows(IllegalStateException::class.java) { post() }
        alerts.diesBeforeConfirming = false
        var restore = alerts.forget(alert())
        post()
        assertEquals(emptyList<Any>(), shown())
        restore()
        post()
        assertTrue(single().isSilent)

        manager.cancelAll()
        restore = alerts.forget(alert())
        post()
        restore()
        post()
        assertEquals(emptyList<Any>(), shown())
        assertEquals(emptyList<Any>(), alerts.owed)
    }

    @Test
    fun `without the permission it stays owed until there is one`() {
        shadowOf(manager).setNotificationsEnabled(false)
        alerts.owe(alert(), AlertAction.New)
        repeat(2) { post() }
        assertEquals(emptyList<Any>(), shown())
        assertEquals(1, alerts.owed.size)
        shadowOf(manager).setNotificationsEnabled(true)
        post()
        assertEquals("Orange alert · Strong wind", single().title)
        assertEquals(emptyList<Any>(), alerts.owed)
    }

    @Test
    fun `the three channels exist from the first start on`() {
        post()
        val channels = manager.notificationChannels.associate { it.id to it.importance }
        val expected = mapOf(
            "alerts.red" to NotificationManager.IMPORTANCE_HIGH, "alerts.orange" to NotificationManager.IMPORTANCE_HIGH,
            "alerts.yellow" to NotificationManager.IMPORTANCE_DEFAULT,
        )
        assertEquals(expected, channels)
        assertEquals("Red alerts", manager.getNotificationChannel("alerts.red").name)
    }

    @Test
    fun `several alerts of one place get a summary, those of another place do not`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.owe(alert(AlertLevel.Red, Phenomenon.Flood), AlertAction.New)
        alerts.owe(alert(phenomenon = Phenomenon.Cold), AlertAction.New, beijing)
        post()
        val summary = shown().single { it.notification.isSummary }.notification
        assertEquals(listOf("Paris", "2 alerts", "alerts.red"), listOf(summary.title, summary.text, summary.channelId))
        assertEquals("only the alerts sound", Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
        assertEquals(3, shown().count { !it.notification.isSummary })
        // A tap on it does the same as the icon of the app. Otherwise Android would open a second window.
        val icon = context.packageManager.getLaunchIntentForPackage(context.packageName)!!.setPackage(null)
        assertTrue(icon.filterEquals(shadowOf(summary.contentIntent).savedIntent))
        assertEquals(2, shown().count { it.notification.group == summary.group && !it.notification.isSummary })

        // One of the two ends, then the other.
        alerts.owe(alert(AlertLevel.Red, Phenomenon.Flood), AlertAction.Over)
        post()
        val smaller = shown().single { it.notification.isSummary }.notification
        assertEquals(listOf("1 alert", "alerts.orange"), listOf(smaller.text, smaller.channelId))
        alerts.owe(alert(), AlertAction.Over)
        post()
        assertEquals(listOf("Orange alert · Extreme cold"), shown().map { it.notification.title })
    }

    @Test
    fun `the time is the one of the place`() {
        alerts.owe(alert(start = now.minusSeconds(60)), AlertAction.New, beijing, paris)
        post()
        assertEquals("北京, Paris · until Dec 24 13:00", single().text)
    }

    @Test
    fun `an alert from the public server says that it is best effort`() {
        alerts.owe(alert().copy(isBestEffort = true), AlertAction.New)
        post()
        assertEquals("Paris · until Dec 24 06:00 · Best effort", single().text)
        assertEquals("until Dec 24 06:00 · Best effort", single().publicVersion.text)
        assertTrue(single().longText, single().longText.startsWith("Paris · until Dec 24 06:00 · Best effort\n"))
    }

    /** Orange until midnight, 18 hours without anything, and then only yellow. */
    private val pausing = checkNotNull(alert().withPeriods(listOf(
        AlertPeriod(now.minusSeconds(60), Instant.parse("2026-12-23T23:00:00Z"), AlertLevel.Orange),
        AlertPeriod(Instant.parse("2026-12-24T17:00:00Z"), Instant.parse("2026-12-24T23:00:00Z"), AlertLevel.Yellow),
    )))

    @Test
    fun `the time belongs to the level in the title`() {
        alerts.owe(pausing, AlertAction.New)
        post()
        assertEquals("Orange alert · Strong wind" to "Paris · until Dec 24 00:00", single().title to single().text)
        assertEquals("until Dec 24 00:00", single().publicVersion.text)
        assertTrue(single().longText, single().longText.startsWith("Paris · until Dec 24 00:00\n"))
        // But it stays until all of the alert is over.
        assertEquals(Duration.between(now, pausing.end).toMillis(), single().timeoutAfter)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `the time belongs to the level in the title, in Chinese`() {
        alerts.owe(pausing, AlertAction.New)
        post()
        assertEquals("橙色预警 · 大风" to "Paris · 至 12月24日 00:00", single().title to single().text)
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `the same in Chinese`() {
        alerts.owe(alert().copy(isBestEffort = true), AlertAction.New)
        post()
        assertEquals("Paris · 至 12月24日 06:00 · 尽力而为", single().text)
    }

    @Test
    fun `a locked phone that hides private content does not show the place`() {
        alerts.owe(alert(), AlertAction.New)
        post()
        val public = single().publicVersion
        assertEquals("Orange alert · Strong wind" to "until Dec 24 06:00", public.title to public.text)
    }

    @Test
    fun `a tap opens the page of this alert`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.owe(alert(phenomenon = Phenomenon.Rain), AlertAction.New)
        post()
        val intents = shown().filterNot { it.notification.isSummary }
            .associate { it.tag to shadowOf(it.notification.contentIntent).savedIntent }
        assertEquals(2, intents.size)
        for ((id, intent) in intents) {
            assertEquals(id, intent.alertId())
            assertEquals("io.github.handsomevictor.weather.MainActivity", intent.component!!.className)
        }
        // Android keeps the last intent and sends it again from the list of recent apps.
        val old = intents.values.first().addFlags(android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(old.alertId())
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun `everything is Chinese in Chinese, except the official text`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.owe(alert(AlertLevel.Red, Phenomenon.Rain, end = now.plusSeconds(3600)), AlertAction.New)
        post()
        val (rain, wind) = shown().map { it.notification }.filterNot { it.isSummary }.sortedByDescending { it.title }
        assertEquals("红色预警 · 强降雨" to "Paris · 至 17:05", rain.title to rain.text)
        assertEquals("橙色预警 · 大风", wind.title)
        assertEquals("Paris · 至 12月24日 06:00\nVent violent sur Paris.", wind.longText)
        assertEquals("2 条预警", shown().single { it.notification.isSummary }.notification.text)
        assertEquals("红色预警", manager.getNotificationChannel("alerts.red").name)
    }

    @Test
    fun `a new language changes what is shown, silently`() {
        alerts.owe(alert(), AlertAction.New)
        alerts.owe(alert(phenomenon = Phenomenon.Rain), AlertAction.New)
        post()
        manager.cancel(alert().id, alert().id.hashCode())
        AppLanguage.Chinese.apply(context)
        runBlocking { notifier.showAgain() }
        val rain = shown().single { !it.notification.isSummary }.notification
        assertEquals("橙色预警 · 强降雨", rain.title)
        assertTrue(rain.isSilent)
        assertEquals("红色预警", manager.getNotificationChannel("alerts.red").name)
        // The next start does not take the new text for a new alert.
        post()
        assertEquals(1, shown().count { !it.notification.isSummary })
    }

    @Test
    fun `Android removes it at its end, without waiting for the app`() {
        alerts.owe(alert(), AlertAction.New)
        post()
        assertEquals(14 * 3600_000L - 300_000L, single().timeoutAfter)
        assertNotNull(single().smallIcon)
        // Another end moves it, and so does another clock.
        alerts.owe(alert(end = now.plusSeconds(3600)), AlertAction.Changed)
        post()
        assertEquals(3600_000L, single().timeoutAfter)
        notifier = newNotifier(now.plusSeconds(600))
        runBlocking { notifier.showAgain() }
        assertEquals(3000_000L, single().timeoutAfter)
        assertTrue(single().isSilent)
    }

    @Test
    fun `an end that nobody has said is not the time to remove it`() {
        alerts.owe(alert(end = now.plusSeconds(3600)).copy(isEndKnown = false), AlertAction.New)
        post()
        assertEquals("only when the app cannot run", 2 * 3600_000L, single().timeoutAfter)
    }

    @Test
    fun `the summary goes away together with the last alert`() {
        alerts.owe(alert(end = now.plusSeconds(3600)), AlertAction.New)
        alerts.owe(alert(phenomenon = Phenomenon.Rain, end = now.plusSeconds(7200)), AlertAction.New)
        post()
        // Half an hour later something else changes. The time of the others goes on from when they were shown.
        notifier = newNotifier(now.plusSeconds(1800))
        alerts.owe(alert(AlertLevel.Yellow, end = now.plusSeconds(3600)), AlertAction.Changed)
        post()
        assertEquals(5400_000L, shown().single { it.notification.isSummary }.notification.timeoutAfter)
    }

    @Test
    fun `what Android has removed at its end comes back silently when the alert goes on`() {
        alerts.owe(alert(end = now.plusSeconds(3600)), AlertAction.New)
        post()
        // As Android does it.
        manager.cancelAll()
        notifier = newNotifier(now.plusSeconds(3700))
        post()
        assertEquals(emptyList<Any>(), shown())
        alerts.owe(alert(end = now.plusSeconds(7200)), AlertAction.Back)
        post()
        assertEquals("Paris · until 18:05" to true, single().text to single().isSilent)
        assertEquals(3500_000L, single().timeoutAfter)
    }

    @Test
    fun `a test says that it is one`() {
        alerts.owe(alert(issuer = "test"), AlertAction.New)
        post()
        assertEquals("Test: Orange alert · Strong wind", single().title)
    }
}
