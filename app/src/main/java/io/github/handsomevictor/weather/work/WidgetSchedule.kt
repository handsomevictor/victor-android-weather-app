package io.github.handsomevictor.weather.work

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.data.local.Settings
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlin.random.Random

/** When the widgets are refreshed. Every kind of work exists at most once. */
class WidgetSchedule @Inject constructor(private val work: WorkManager, private val clock: Clock, private val settings: Settings) {
    /** Every hour, or as often as the user wants, when there is a network. Without one it runs as soon as there is one. */
    suspend fun start() = plan(ExistingPeriodicWorkPolicy.KEEP)

    fun stop() = ALL.forEach { work.cancelUniqueWork(it) }

    /**
     * Plans the next refresh again: after each one, and when the interval or the clock was changed. It comes a few
     * minutes after the hour, where the widgets change anyway. Otherwise the phone would wake up twice.
     */
    suspend fun alignNextHour() = plan(ExistingPeriodicWorkPolicy.UPDATE)

    private suspend fun plan(policy: ExistingPeriodicWorkPolicy) {
        val interval = settings.widgetInterval.first()
        // Not the same minute on every phone, to spread the requests to the source.
        val next = nextRefresh(clock.instant(), ZoneId.systemDefault(), interval) + Duration.ofSeconds(Random.nextLong(30, 240))
        work.enqueueUniquePeriodicWork(HOURLY, policy, regular(interval, next))
    }

    /** Also without a network: then the widget can say so. */
    fun refreshNow() {
        val request = refresh(RefreshTrigger.WidgetAdded).setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
    }

    fun refreshWhenConnected() {
        work.enqueueUniqueWork(RECONNECTED, ExistingWorkPolicy.KEEP, refresh(RefreshTrigger.Reconnected).setConstraints(NETWORK).build())
    }

    fun refreshBeforeRain(running: String?) {
        val request = refresh(RefreshTrigger.BeforeRain).setConstraints(NETWORK).setInitialDelay(RAIN_DELAY).build()
        work.enqueueUniqueWork(RAIN, policy(RAIN, running, ExistingWorkPolicy.KEEP), request)
    }

    /** @param time null when nothing would change without new data. */
    fun redrawAt(time: Instant?, running: String?) {
        if (time == null) {
            if (running != REDRAW) work.cancelUniqueWork(REDRAW)
            return
        }
        val delay = Duration.between(clock.instant(), time).coerceAtLeast(Duration.ZERO)
        val request = OneTimeWorkRequestBuilder<RedrawWorker>().setInitialDelay(delay).build()
        work.enqueueUniqueWork(REDRAW, policy(REDRAW, running, ExistingWorkPolicy.REPLACE), request)
    }

    /** A worker that plans its own next run must not cancel itself, and it must not see itself as the existing work. */
    private fun policy(name: String, running: String?, other: ExistingWorkPolicy) =
        if (name == running) ExistingWorkPolicy.APPEND_OR_REPLACE else other

    private fun refresh(trigger: RefreshTrigger) = OneTimeWorkRequestBuilder<RefreshWorker>()
        .setInputData(workDataOf(RefreshWorker.TRIGGER to trigger.name))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)

    private fun regular(interval: RefreshInterval, next: Instant): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<RefreshWorker>(interval.duration)
            .setInputData(workDataOf(RefreshWorker.TRIGGER to RefreshTrigger.Hourly.name))
            .setConstraints(NETWORK)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF)
            .setNextScheduleTimeOverride(next.toEpochMilli())
            .build()

    companion object {
        /** The regular refresh. The name is older than the setting, a new one would leave the old work running. */
        const val HOURLY = "widget.hourly"
        const val NOW = "widget.now"
        const val RECONNECTED = "widget.reconnected"
        const val RAIN = "widget.rain"
        const val REDRAW = "widget.redraw"
        val ALL = listOf(HOURLY, NOW, RECONNECTED, RAIN, REDRAW)

        private val NETWORK = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        private val RAIN_DELAY: Duration = Duration.ofMinutes(15)
        private val BACKOFF: Duration = Duration.ofMinutes(1)
    }
}

/** The next full hour in [zone]. With a short interval also the half hour, with a long one an hour is left out. */
internal fun nextRefresh(now: Instant, zone: ZoneId, interval: RefreshInterval): Instant {
    val step = minOf(interval.duration, Duration.ofHours(1)).seconds
    // Computed with the offset, because the clocks of some countries are half an hour beside the others.
    val sinceStep = Math.floorMod(now.epochSecond + zone.rules.getOffset(now).totalSeconds, step)
    return now.truncatedTo(ChronoUnit.SECONDS) - Duration.ofSeconds(sinceStep) + interval.duration
}

/**
 * When the widgets have to be drawn again if no refresh does it before. A little after the change, so
 * that the regular refresh usually comes first and this never runs.
 *
 * @param changesAt when the shown data looks different, for example because the next hour has begun.
 * @param midnightIn the time zone when the date has to be changed at midnight.
 */
fun nextRedraw(now: Instant, changesAt: Instant?, midnightIn: ZoneId?): Instant? {
    val midnight = midnightIn?.let { now.atZone(it).toLocalDate().plusDays(1).atStartOfDay(it).toInstant() }
    return listOfNotNull(changesAt?.plus(AFTER_CHANGE), midnight).minOrNull()
}

private val AFTER_CHANGE: Duration = Duration.ofMinutes(5)
