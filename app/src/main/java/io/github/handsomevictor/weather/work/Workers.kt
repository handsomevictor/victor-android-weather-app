package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.handsomevictor.weather.data.repo.CheckReason

/** Refreshes the widgets. Running it twice gives the same as running it once. */
@HiltWorker
class RefreshWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val refresher: WidgetRefresher,
    private val alerts: AlertPolling,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val trigger = inputData.getString(TRIGGER)?.let { name -> RefreshTrigger.entries.firstOrNull { it.name == name } } ?: RefreshTrigger.Hourly
        val outcome = refresher.refresh(trigger)
        // The phone is awake and the network is there, so this costs almost nothing. The alerts have other servers than the forecast: when
        // that one cannot be reached, they may still answer.
        if (outcome != RefreshOutcome.NoConnection) alerts.check(CheckReason.WidgetRefresh)
        val retry = when (outcome) {
            RefreshOutcome.SourceError -> true
            // Every other work leaves this to the one that waits for a network.
            RefreshOutcome.NoConnection, RefreshOutcome.Unreachable -> trigger == RefreshTrigger.Reconnected
            else -> false
        }
        if (retry && runAttemptCount < MAX_RETRIES) return Result.retry()
        if (trigger == RefreshTrigger.Hourly) refresher.planNextRefresh()
        // After a failure the old data stays. The next hour brings the next attempt.
        return if (outcome.succeeded) Result.success() else Result.failure()
    }

    companion object {
        const val TRIGGER = "trigger"
        const val MAX_RETRIES = 3
    }
}

/** Draws the widgets again without loading anything: the next hour has begun, or the data has become old. */
@HiltWorker
class RedrawWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val refresher: WidgetRefresher,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        refresher.redraw(running = WidgetSchedule.REDRAW)
        return Result.success()
    }
}
