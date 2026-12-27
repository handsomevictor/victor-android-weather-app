package io.github.handsomevictor.weather.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.data.repo.CheckReason
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/**
 * Shortly after the times at which Météo-France publishes. Twice at 6 and at 16 o'clock, because the data can be some
 * minutes late.
 */
enum class FixedTime(val time: LocalTime) {
    Morning(LocalTime.of(6, 5)),
    MorningAgain(LocalTime.of(6, 20)),
    Forenoon(LocalTime.of(10, 5)),
    Afternoon(LocalTime.of(16, 5)),
    AfternoonAgain(LocalTime.of(16, 20)),
    Evening(LocalTime.of(22, 5)),
    ;

    /** On the clock of France, in summer and in winter, wherever the phone is. */
    fun nextAfter(now: Instant): Instant {
        val today = now.atZone(FRANCE).toLocalDate()
        return listOf(today, today.plusDays(1)).map { it.atTime(time).atZone(FRANCE).toInstant() }.first { it > now }
    }

    companion object {
        val FRANCE: ZoneId = ZoneId.of("Europe/Paris")

        fun nextAfter(now: Instant): Instant = entries.minOf { it.nextAfter(now) }
    }
}

/**
 * When the app looks for alerts while it is closed. Every kind of work exists at most once, and planning again changes nothing.
 *
 * Some functions take the name of the work that calls them. A work that plans its own next run must not cancel itself.
 */
class AlertSchedule @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val work: WorkManager,
    private val clock: Clock,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Android allows alarms on the minute as soon as the battery settings do not limit the app. No permission is needed for that. */
    val isExact: Boolean get() = alarms.canScheduleExactAlarms()

    /**
     * @param interval between two checks from now on.
     * @param justChecked every successful check counts, whatever has caused it. So the phone does not wake up again shortly after.
     */
    suspend fun planChecks(interval: Duration, justChecked: Boolean, running: String? = null) {
        // Without a new check the plan stays: a check that waits for the network is due as soon as there is one.
        val policy = if (justChecked) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP
        val request = PeriodicWorkRequestBuilder<AlertWorker>(interval)
            .setInputData(workDataOf(AlertWorker.REASON to CheckReason.Periodic.name))
            .setConstraints(NETWORK)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)
            .setNextScheduleTimeOverride((clock.instant() + interval).toEpochMilli())
            .build()
        work.enqueueUniquePeriodicWork(PERIODIC, policy, request).await()
        planTimer(interval, justChecked)
        planFixedTimes(running)
    }

    /**
     * On a quiet phone Android starts a work late by up to three quarters of its delay: after 26 minutes instead of 15. All works
     * of the phone share one timer, and Android sets it anew whenever it goes off. So a work that does nothing, somewhat earlier,
     * leaves only a short rest that can be late. With this share the check is at most a quarter late.
     */
    private suspend fun planTimer(interval: Duration, justChecked: Boolean) {
        val policy = if (justChecked) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        val request = OneTimeWorkRequestBuilder<AlertTimerWorker>().setInitialDelay(interval.multipliedBy(7).dividedBy(10)).build()
        work.enqueueUniqueWork(TIMER, policy, request).await()
    }

    /** One of the fixed times has come, by an alarm or by a work that was late. The check itself waits for a network. */
    suspend fun onFixedTime(running: String? = null) {
        val request = OneTimeWorkRequestBuilder<AlertWorker>()
            .setInputData(workDataOf(AlertWorker.REASON to CheckReason.FixedTime.name))
            .setConstraints(NETWORK)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        work.enqueueUniqueWork(FIXED_TIME, ExistingWorkPolicy.KEEP, request).await()
        planFixedTimes(running)
    }

    /** The phone can have changed its battery settings since the last time, and Android does not tell. */
    private suspend fun planFixedTimes(running: String?) {
        if (isExact && setAlarms()) {
            if (running != FIXED_TIME_LATE) work.cancelUniqueWork(FIXED_TIME_LATE).await()
        } else {
            cancelAlarms()
            runAt(FIXED_TIME_LATE, OneTimeWorkRequestBuilder<AlertTimeWorker>(), FixedTime.nextAfter(clock.instant()), running)
        }
    }

    /** @param end when an alert is over by itself, null when there is none. */
    suspend fun planEnd(end: Instant?, running: String? = null) {
        if (end != null) {
            runAt(END, OneTimeWorkRequestBuilder<AlertEndWorker>(), end + AFTER_END, running)
        } else if (running != END) {
            work.cancelUniqueWork(END).await()
        }
    }

    suspend fun stopChecks() {
        cancelAlarms()
        // All of them before waiting for the first: one of them can be the work that calls this.
        CHECKS.map { work.cancelUniqueWork(it) }.forEach { it.await() }
    }

    private suspend fun runAt(name: String, request: OneTimeWorkRequest.Builder, time: Instant, running: String?) {
        val delay = Duration.between(clock.instant(), time).coerceAtLeast(Duration.ZERO)
        val policy = if (name == running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
        work.enqueueUniqueWork(name, policy, request.setInitialDelay(delay).build()).await()
    }

    /** @return false when Android has changed its mind since [isExact]. */
    private fun setAlarms(): Boolean = try {
        for (time in FixedTime.entries) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.nextAfter(clock.instant()).toEpochMilli(), intent(time))
        }
        true
    } catch (_: SecurityException) {
        false
    }

    private fun cancelAlarms() = FixedTime.entries.forEach { alarms.cancel(intent(it)) }

    private fun intent(time: FixedTime): PendingIntent {
        val intent = Intent(context, AlertAlarmReceiver::class.java).setAction("$ALARM.${time.name}")
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val PERIODIC = "alerts.periodic"
        const val TIMER = "alerts.timer"
        const val FIXED_TIME = "alerts.fixedTime"

        /** Takes the place of the alarms when they are not allowed. */
        const val FIXED_TIME_LATE = "alerts.fixedTimeLate"
        const val END = "alerts.end"
        private val CHECKS = listOf(PERIODIC, TIMER, FIXED_TIME, FIXED_TIME_LATE)

        private const val ALARM = "io.github.handsomevictor.weather.CHECK_ALERTS"
        private val NETWORK = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        private val BACKOFF: Duration = Duration.ofMinutes(1)
        private val AFTER_END: Duration = Duration.ofMinutes(1)
    }
}
