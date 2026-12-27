package io.github.handsomevictor.weather.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.ThemeChoice
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.stateNow
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Saves what the user chooses. The scope of the app finishes it, also when the app is closed right after the tap. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: Settings,
    private val widgets: Widgets,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    val theme: StateFlow<ThemeChoice> = settings.theme.stateNow(viewModelScope)

    fun setTheme(theme: ThemeChoice) {
        scope.launch {
            settings.setTheme(theme)
            theme.apply(context)
        }
    }

    val showsSky: StateFlow<Boolean> = settings.showsSky.stateNow(viewModelScope)

    fun setShowsSky(on: Boolean) {
        scope.launch { settings.setShowsSky(on) }
    }

    fun setFontSize(size: FontSize) {
        scope.launch { settings.setFontSize(size) }
    }

    fun setTemperatureUnit(unit: TemperatureUnit) {
        scope.launch {
            settings.setTemperatureUnit(unit)
            widgets.update()
            widgets.updatePreviews()
        }
    }

    fun setWindUnit(unit: WindUnit) {
        scope.launch {
            settings.setWindUnit(unit)
            widgets.update()
            widgets.updatePreviews()
        }
    }

    fun setPrecipitationUnit(unit: PrecipitationUnit) {
        scope.launch { settings.setPrecipitationUnit(unit) }
    }
}
