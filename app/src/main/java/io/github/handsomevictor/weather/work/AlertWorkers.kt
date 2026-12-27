package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.handsomevictor.weather.data.repo.AlertFailure
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason

/** Looks for alerts. It never fails: the log says what went wrong, and the next check is planned. */
@HiltWorker
class AlertWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val alerts: AlertPolling,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val reason = CheckReason.entries.firstOrNull { it.name == inputData.getString(REASON) } ?: CheckReason.Periodic
        val outcome = alerts.check(reason)
        val passes = outcome is CheckOutcome.Failed && outcome.reason in PASSING
        return if (passes && runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
    }

    companion object {
        const val REASON = "reason"
        const val MAX_RETRIES = 3

        /** Worth another try some minutes later. */
        private val PASSING = setOf(AlertFailure.NoConnection, AlertFailure.Unreachable, AlertFailure.SourceError)
    }
}

/** Does nothing. That it is planned makes Android start the next check on time. See [AlertSchedule]. */
class AlertTimerWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = Result.success()
}

/** Does what the alarm does, on a phone that does not allow exact alarms. */
@HiltWorker
class AlertTimeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val schedule: AlertSchedule,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        schedule.onFixedTime(running = AlertSchedule.FIXED_TIME_LATE)
        return Result.success()
    }
}

/** Takes the notification away when its alert is over. Also without a network. */
@HiltWorker
class AlertEndWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val alerts: AlertPolling,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        alerts.check(CheckReason.Periodic, running = AlertSchedule.END)
        return Result.success()
    }
}
