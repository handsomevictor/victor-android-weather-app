package io.github.handsomevictor.weather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Android calls these when a widget appears, changes its size or goes away. */
abstract class WeatherWidgetProvider : AppWidgetProvider() {
    @Inject lateinit var widgets: Widgets

    @Inject lateinit var refresher: WidgetRefresher

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async(scope) {
        refresher.onWidgetsAppeared()
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        async(scope) { widgets.update(setOf(id)) }

    override fun onDisabled(context: Context) = async(scope) { refresher.onWidgetsRemoved() }
}

@AndroidEntryPoint
class ClockWidget : WeatherWidgetProvider()

@AndroidEntryPoint
class SquareWidget : WeatherWidgetProvider()

@AndroidEntryPoint
class WeatherWidget : WeatherWidgetProvider()

/** The clock, the time zone or the language of the phone has changed, or the app was updated. */
@AndroidEntryPoint
class PhoneChangeReceiver : BroadcastReceiver() {
    @Inject lateinit var refresher: WidgetRefresher

    @Inject lateinit var widgets: Widgets

    @Inject lateinit var places: PlaceRepository

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> async(scope) { refresher.onClockChanged() }
            Intent.ACTION_LOCALE_CHANGED -> async(scope) {
                refresher.redraw()
                if (places.translateNames()) refresher.redraw()
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> async(scope) {
                // An update can have deleted a name that was wrong.
                if (places.translateNames()) refresher.redraw()
                widgets.updatePreviews()
            }
        }
    }
}

/** Keeps the process alive until [block] has ended. */
internal fun BroadcastReceiver.async(scope: CoroutineScope, block: suspend () -> Unit) {
    val pending = goAsync()
    scope.launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}
