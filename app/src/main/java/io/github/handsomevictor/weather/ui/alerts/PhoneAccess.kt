package io.github.handsomevictor.weather.ui.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.handsomevictor.weather.notify.AlertChannel
import io.github.handsomevictor.weather.notify.notificationSettings
import io.github.handsomevictor.weather.ui.components.rememberPermissionQuestion

/** What the phone lets the app do. The user can change it outside of the app at any time. */
@Immutable
data class PhoneAccess(
    val notifications: Boolean,
    /** The levels whose notifications are switched off. */
    val blocked: Set<AlertChannel>,
    /** The battery settings do not limit the app. */
    val battery: Boolean,
    /** The checks at the fixed times can be on the minute. */
    val exactAlarms: Boolean,
)

private fun Context.phoneAccess() = PhoneAccess(
    notifications = getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
    blocked = AlertChannel.blocked(this),
    battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
    exactAlarms = getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
)

/** Read again whenever the user comes back to the page, for example from the settings of the phone. */
@Composable
fun rememberPhoneAccess(onChanged: () -> Unit): State<PhoneAccess> {
    val context = LocalContext.current
    val changed by rememberUpdatedState(onChanged)
    val access = remember { mutableStateOf(context.phoneAccess()) }
    LifecycleResumeEffect(Unit) {
        val now = context.phoneAccess()
        if (now != access.value) {
            access.value = now
            changed()
        }
        onPauseOrDispose {}
    }
    return access
}

@Composable
fun rememberNotificationQuestion(): () -> Unit = rememberPermissionQuestion(Manifest.permission.POST_NOTIFICATIONS, settings = { notificationSettings() }) {}
