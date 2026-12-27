package io.github.handsomevictor.weather.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_HIGH
import android.app.NotificationManager.IMPORTANCE_NONE
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.alerts.AlertLevel

/**
 * One channel for each level, so that the user can change the sound of each in the settings of the phone.
 *
 * @param id never changes, because Android keeps the choices of the user under it.
 */
enum class AlertChannel(
    val level: AlertLevel,
    val id: String,
    private val importance: Int,
    @param:StringRes val label: Int,
    @param:StringRes private val description: Int,
) {
    Red(AlertLevel.Red, "alerts.red", IMPORTANCE_HIGH, R.string.alert_channel_red, R.string.alert_channel_red_text),
    Orange(AlertLevel.Orange, "alerts.orange", IMPORTANCE_HIGH, R.string.alert_channel_orange, R.string.alert_channel_orange_text),
    Yellow(AlertLevel.Yellow, "alerts.yellow", IMPORTANCE_DEFAULT, R.string.alert_channel_yellow, R.string.alert_channel_yellow_text),
    ;

    /** Also with a silent ringtone, the two serious levels can be felt. */
    private fun create(context: Context) = NotificationChannel(id, context.getString(label), importance).also {
        it.description = context.getString(description)
        if (importance == IMPORTANCE_HIGH) it.enableVibration(true)
    }

    companion object {
        fun of(level: AlertLevel) = entries.first { it.level == level }

        /** Doing it again only changes the names, after a change of the language. */
        fun createAll(context: Context) =
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(entries.map { it.create(context) })

        /** The ones that the user has switched off in the settings of the phone. */
        fun blocked(context: Context): Set<AlertChannel> {
            val manager = context.getSystemService(NotificationManager::class.java)
            return entries.filter { manager.getNotificationChannel(it.id)?.importance == IMPORTANCE_NONE }.toSet()
        }
    }
}

/** The page of the phone with the notifications of this app, or with one of its channels. */
fun Context.notificationSettings(channel: AlertChannel? = null): Intent =
    Intent(if (channel == null) Settings.ACTION_APP_NOTIFICATION_SETTINGS else Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .apply { if (channel != null) putExtra(Settings.EXTRA_CHANNEL_ID, channel.id) }
