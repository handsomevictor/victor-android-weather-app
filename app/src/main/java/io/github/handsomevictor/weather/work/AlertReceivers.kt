package io.github.handsomevictor.weather.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.notify.AlertNotifier
import io.github.handsomevictor.weather.widget.async
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

/** One of the fixed times has come. Android gives only some seconds here, so the check itself is a work. */
@AndroidEntryPoint
class AlertAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var schedule: AlertSchedule

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) = async(scope) { schedule.onFixedTime() }
}

/** The phone has started, its clock or language was changed, or the app was updated. */
@AndroidEntryPoint
class AlertPhoneReceiver : BroadcastReceiver() {
    @Inject lateinit var alerts: AlertPolling

    @Inject lateinit var notifier: AlertNotifier

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> async(scope) { alerts.restore() }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> async(scope) { alerts.onClockChanged() }
            Intent.ACTION_LOCALE_CHANGED -> async(scope) { notifier.showAgain() }
        }
    }
}
