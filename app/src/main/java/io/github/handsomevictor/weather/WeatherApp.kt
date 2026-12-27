package io.github.handsomevictor.weather

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.hilt.work.HiltWorkerFactory
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.notify.AlertNotifier
import io.github.handsomevictor.weather.ui.theme.SystemMotion
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.work.Configuration as WorkConfiguration

@HiltAndroidApp
class WeatherApp : Application(), WorkConfiguration.Provider {
    @Inject lateinit var workers: HiltWorkerFactory

    // Lazy: these need WorkManager, and WorkManager needs the factory above.
    @Inject lateinit var refresher: Lazy<WidgetRefresher>

    @Inject lateinit var notifier: Lazy<AlertNotifier>

    @Inject lateinit var settings: Settings

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    private lateinit var configuration: Configuration

    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder().setWorkerFactory(workers).build()

    override fun onCreate() {
        super.onCreate()
        configuration = Configuration(resources.configuration)
        // MainActivity needs them for its first frame. The file is read while the activity is being created.
        scope.launch { settings.units.first() }
        SystemMotion.install(this)
    }

    /** The language of the app was changed, for example. The texts of the widgets are made by the app. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val changes = configuration.updateFrom(newConfig)
        if (changes and IRRELEVANT.inv() != 0) scope.launch { refresher.get().redraw() }
        if (changes and ActivityInfo.CONFIG_LOCALE != 0) scope.launch { notifier.get().showAgain() }
    }

    private companion object {
        /** The widgets are not in the window of the app, and they carry both themes. */
        const val IRRELEVANT = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_UI_MODE or
            ActivityInfo.CONFIG_KEYBOARD or ActivityInfo.CONFIG_KEYBOARD_HIDDEN or ActivityInfo.CONFIG_NAVIGATION
    }
}
