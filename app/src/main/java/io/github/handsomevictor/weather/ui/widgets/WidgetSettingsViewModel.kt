package io.github.handsomevictor.weather.ui.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.data.local.RefreshLogDao
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.stateNow
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.widget.WidgetKind
import io.github.handsomevictor.weather.widget.Widgets
import io.github.handsomevictor.weather.work.RefreshOutcome
import io.github.handsomevictor.weather.work.RefreshTrigger
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

data class LoggedRefresh(val id: Long, val time: Instant, val trigger: RefreshTrigger?, val outcome: RefreshOutcome?)
data class WidgetSettingsState(val systemColors: Boolean, val refreshes: List<LoggedRefresh>)

@HiltViewModel
class WidgetSettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    log: RefreshLogDao,
    private val settings: Settings,
    private val widgets: Widgets,
    private val refresher: WidgetRefresher,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    val interval: StateFlow<RefreshInterval> = settings.widgetInterval.stateNow(viewModelScope)

    val state = combine(settings.systemWidgetColors, log.observe()) { systemColors, rows ->
        WidgetSettingsState(
            systemColors,
            rows.map { row ->
                LoggedRefresh(
                    row.id, Instant.ofEpochSecond(row.time),
                    RefreshTrigger.entries.firstOrNull { it.name == row.trigger }, RefreshOutcome.entries.firstOrNull { it.name == row.outcome },
                )
                // Whoever opens the app often would only see that.
            }.filter { it.trigger?.isInApp != true },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setSystemColors(on: Boolean) {
        scope.launch {
            settings.setSystemWidgetColors(on)
            widgets.update()
        }
    }

    /** The next refresh is planned again at once. */
    fun setInterval(interval: RefreshInterval) {
        scope.launch {
            settings.setWidgetInterval(interval)
            refresher.planNextRefresh()
        }
    }

    /** Asks the launcher. It then shows its own question. */
    fun addToHomeScreen(kind: WidgetKind) {
        viewModelScope.launch {
            val preview = Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, widgets.preview(kind)) }
            AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, kind.provider), preview, null)
        }
    }

    /** The app may use the position from now on. */
    fun onLocationAllowed() {
        scope.launch { refresher.refresh(RefreshTrigger.AppOpened, inApp = true) }
    }
}
