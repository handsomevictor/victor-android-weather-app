package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import kotlinx.coroutines.flow.first
import java.time.Duration
import javax.inject.Inject

/** Looks for a new version of the app. It never loads or installs one. */
@HiltWorker
class UpdateWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted parameters: WorkerParameters,
    private val updates: UpdateRepository,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        updates.checkIfDue()
        // Also when it did not work, for example because GitHub asks for a pause: tomorrow is early enough.
        return Result.success()
    }
}

/** When the app looks for a new version by itself: once a day, and only with a network. */
class UpdateSchedule @Inject constructor(private val work: WorkManager, private val settings: UpdateSettings) {
    /** What is planned already stays as it is. */
    suspend fun start() {
        if (settings.checksAutomatically.first()) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(Duration.ofDays(1))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            work.cancelUniqueWork(NAME)
        }
    }

    suspend fun setAutomatic(on: Boolean) {
        settings.setChecksAutomatically(on)
        start()
    }

    companion object {
        const val NAME = "update.check"
    }
}
