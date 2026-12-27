package io.github.handsomevictor.weather.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import dagger.hilt.android.AndroidEntryPoint
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import io.github.handsomevictor.weather.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Android tells here how an installation goes on. After an update this already runs in the new version. */
@AndroidEntryPoint
class InstallReceiver : BroadcastReceiver() {
    @Inject lateinit var installer: UpdateInstaller

    @Inject lateinit var updates: UpdateRepository

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        installer.onResult(intent)
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE) != PackageInstaller.STATUS_SUCCESS) return
        val pending = goAsync()
        scope.launch {
            try {
                updates.deleteFiles()
            } finally {
                pending.finish()
            }
        }
    }
}
