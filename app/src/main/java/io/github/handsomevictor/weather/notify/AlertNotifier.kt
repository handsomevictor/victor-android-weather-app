package io.github.handsomevictor.weather.notify

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.ui.alerts.alertTimeAndNote
import io.github.handsomevictor.weather.ui.alerts.alertTitle
import io.github.handsomevictor.weather.ui.alerts.names
import io.github.handsomevictor.weather.ui.alerts.officialText
import io.github.handsomevictor.weather.ui.alerts.zone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** Makes the notifications of the phone the same as what the rules say. See the table in docs/06-notifications.md. */
@Singleton
class AlertNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val alerts: AlertRepository,
    private val clock: Clock,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val oneAtATime = Mutex()

    /**
     * What went away together with its place. When the user takes that back, it comes back without a sound, and what the user had
     * removed does not.
     */
    private val withdrawn = mutableMapOf<String, Notification>()

    /** Shows, changes and removes what is still owed. Safe to call at any time: nothing sounds twice. */
    suspend fun post() = oneAtATime.withLock {
        val texts = context.inAppLanguage()
        // Also when nothing is owed: the user can already look at them in the settings of the phone.
        AlertChannel.createAll(texts)
        val shown = shown()
        // Their place was deleted, and they went with it.
        val gone = shown.filterKeys { alerts.alert(it).first() == null }
        gone.keys.forEach { manager.cancel(it, it.hashCode()) }
        shown -= gone.keys
        withdrawn += gone

        val pending = alerts.pending()
        if (pending.isEmpty() && gone.isEmpty()) return@withLock
        // Android throws away what the user does not allow. It keeps the old notification then, with a level that is wrong now.
        val allowed = if (manager.areNotificationsEnabled()) AlertChannel.entries - AlertChannel.blocked(context) else emptyList()
        for (item in pending) {
            val id = item.alert.id
            when {
                item.action == AlertAction.Over || AlertChannel.of(item.alert.level) !in allowed -> {
                    manager.cancel(id, id.hashCode())
                    shown -= id
                    // What the user has to be told stays owed until it is allowed.
                    if (item.action != AlertAction.Over && item.action != AlertAction.Changed) continue
                }
                // The user has removed it. Only a higher level brings it back.
                item.action == AlertAction.Changed -> if (id in shown || id in withdrawn) {
                    shown[id] = show(texts, item.alert, item.places, item.revision, sounds = false)
                }
                shown[id]?.revision != item.revision -> {
                    // The app can be killed after the sound and before it could say so.
                    val isHeard = (shown[id] ?: withdrawn[id]).let { it != null && it.revision >= item.soundsSince }
                    shown[id] = show(texts, item.alert, item.places, item.revision, sounds = item.action.sounds && !isHeard)
                }
            }
            alerts.confirm(item, isShown = id in shown)
            withdrawn -= id
        }
        summarize(texts, shown)
    }

    /** After a change of the language or of the clock. Silent, and what the user has removed stays away. */
    suspend fun showAgain() = oneAtATime.withLock {
        val texts = context.inAppLanguage()
        AlertChannel.createAll(texts)
        val shown = shown()
        for ((id, old) in shown.toMap()) {
            val details = alerts.alert(id).first()?.takeIf { it.places.isNotEmpty() } ?: continue
            shown[id] = show(texts, details.alert, details.places, old.revision, sounds = false)
        }
        summarize(texts, shown)
    }

    /** What the phone shows now, by the id of the alert. */
    private fun shown(): MutableMap<String, Notification> =
        active().filter { !it.notification.isSummary }.associateTo(mutableMapOf()) { it.tag to it.notification }

    /** Only those of this class. The app and Android itself can have others. */
    private fun active() = manager.activeNotifications.filter { it.tag != null && it.notification.group?.startsWith(GROUP) == true }

    private fun show(texts: Context, alert: Alert, places: List<Place>, revision: Long, sounds: Boolean): Notification {
        val resources = texts.resources
        // The note is at the end: when the line is too long for the phone, it is the part that can go.
        val time = resources.alertTimeAndNote(alert, clock.instant(), places.first().zone)
        val line = resources.getString(R.string.alert_notification_text, resources.names(places), time)
        val sentence = resources.officialText(alert)?.headline
        // Android does this to the second. The app also does it, but its work can be late by many minutes. When it turns out that the
        // alert goes on, the rules bring it back without a sound. The end can be a guess: then this is only for a phone that does not let
        // the app run.
        val removal = if (alert.isEndKnown) alert.end else alert.end + SPARE_TIME
        val notification = builder(texts, alert.level)
            .setContentTitle(resources.alertTitle(alert))
            .setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(listOfNotNull(line, sentence).joinToString("\n")))
            // On a locked phone that hides private content: everything but the place.
            .setPublicVersion(builder(texts, alert.level).setContentTitle(resources.alertTitle(alert)).setContentText(time).build())
            .setWhen(alert.sourceTime.coerceIn(clock.instant() - OLDEST, clock.instant()).toEpochMilli())
            .setShowWhen(true)
            .setContentIntent(open(texts.alertIntent(alert.id)))
            .setOnlyAlertOnce(!sounds)
            .setGroup("$GROUP${places.first().id}")
            // Without a sound also when the user removes it in this moment, so that it counts as a new one.
            .setGroupAlertBehavior(if (sounds) Notification.GROUP_ALERT_ALL else Notification.GROUP_ALERT_SUMMARY)
            .setTimeoutAfter(timeUntil(removal))
            .addExtras(
                Bundle().apply {
                    putLong(REVISION, revision)
                    putLong(REMOVAL, removal.toEpochMilli())
                    putString(PLACE, resources.names(places.take(1)))
                },
            )
            .build()
        manager.notify(alert.id, alert.id.hashCode(), notification)
        return notification
    }

    private fun timeUntil(time: Instant): Long = Duration.between(clock.instant(), time).toMillis().coerceAtLeast(1)

    /** Several alerts of one place are folded into one. */
    private fun summarize(texts: Context, shown: Map<String, Notification>) {
        val groups = shown.values.groupBy { it.group }
        val summaries = active().filter { it.notification.isSummary }.map { it.tag }
        for (group in groups.keys + summaries) {
            val members = groups[group].orEmpty()
            when {
                members.isEmpty() -> manager.cancel(group, group.hashCode())
                // Android would remove the last alert together with its summary, so the summary stays as long as there is one.
                members.size > 1 || group in summaries -> manager.notify(group, group.hashCode(), summary(texts, group, members))
            }
        }
    }

    private fun summary(texts: Context, group: String, members: List<Notification>): Notification {
        val level = AlertChannel.entries.first { channel -> members.any { it.channelId == channel.id } }.level
        val count = texts.resources.getQuantityString(R.plurals.alert_group, members.size, members.size)
        val place = members.first().extras.getString(PLACE)
        val style = Notification.InboxStyle().setSummaryText(place)
        members.forEach { style.addLine(it.extras.getCharSequence(Notification.EXTRA_TITLE)) }
        return builder(texts, level)
            .setContentTitle(place)
            .setContentText(count)
            .setStyle(style)
            .setContentIntent(open(texts.appIntent()))
            .setGroup(group)
            .setGroupSummary(true)
            // The alerts themselves make the sound.
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .setWhen(members.maxOf { it.`when` })
            .setShowWhen(true)
            // Alone it would look like an alert.
            .setTimeoutAfter(timeUntil(members.maxOf { it.removal }))
            .build()
    }

    private fun builder(texts: Context, level: AlertLevel) = Notification.Builder(texts, AlertChannel.of(level).id)
        .setSmallIcon(R.drawable.ic_warning)
        .setColor(texts.getColor(level.color))

    private fun open(intent: Intent) =
        PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Android makes it lighter or darker until it is readable on its own background. */
    private val AlertLevel.color
        get() = when (this) {
            AlertLevel.Red -> R.color.light_alert_red_text
            AlertLevel.Orange -> R.color.light_alert_orange_text
            AlertLevel.Yellow -> R.color.light_alert_yellow_text
        }

    private val Notification.isSummary get() = flags and Notification.FLAG_GROUP_SUMMARY != 0
    private val Notification.revision get() = extras.getLong(REVISION)
    private val Notification.removal: Instant get() = Instant.ofEpochMilli(extras.getLong(REMOVAL))

    private companion object {
        const val GROUP = "alerts.place."
        const val REVISION = "alerts.revision"
        const val REMOVAL = "alerts.removal"
        const val PLACE = "alerts.place"
        val SPARE_TIME: Duration = Duration.ofHours(1)

        /** Android 16 throws away a new notification with a time of more than 14 days ago. A flood can last longer. */
        val OLDEST: Duration = Duration.ofDays(7)
    }
}
