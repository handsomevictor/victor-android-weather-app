package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SwitchRow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
internal class GlobeSettingsViewModel @Inject constructor(private val settings: GlobeSettings) : ViewModel() {
    /** Null until it is read, which takes a few milliseconds. */
    val showsBorders: StateFlow<Boolean?> = settings.showsBorders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val updatesItself: StateFlow<Boolean?> = settings.updatesItself.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val loadsAll: StateFlow<Boolean?> = settings.loadsAll.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setLoadsAll(on: Boolean) {
        viewModelScope.launch { settings.setLoadsAll(on) }
    }

    fun setUpdatesItself(on: Boolean) {
        viewModelScope.launch { settings.setUpdatesItself(on) }
    }

    fun setShowsBorders(on: Boolean) {
        viewModelScope.launch { settings.setShowsBorders(on) }
    }
}

/** The card of the globe on the settings page. */
@Composable
internal fun GlobeSettingsCard(model: GlobeSettingsViewModel = hiltViewModel()) {
    val showsBorders by model.showsBorders.collectAsStateWithLifecycle()
    val updatesItself by model.updatesItself.collectAsStateWithLifecycle()
    val loadsAll by model.loadsAll.collectAsStateWithLifecycle()
    GlobeSettingsCard(updatesItself, model::setUpdatesItself, loadsAll, model::setLoadsAll, showsBorders, model::setShowsBorders)
}

@Composable
internal fun GlobeSettingsCard(
    updatesItself: Boolean?, onUpdatesItself: (Boolean) -> Unit, loadsAll: Boolean?, onLoadsAll: (Boolean) -> Unit,
    showsBorders: Boolean?, onShowsBorders: (Boolean) -> Unit,
) {
    SettingsCard(stringResource(R.string.tab_globe)) {
        // A new switch when the choice is read. Otherwise it would move although nobody has touched it.
        key(updatesItself == null) {
            SwitchRow(stringResource(R.string.globe_updates), stringResource(R.string.globe_updates_text), updatesItself != false, onUpdatesItself)
        }
        key(loadsAll == null) {
            SwitchRow(stringResource(R.string.globe_loads_all), stringResource(R.string.globe_loads_all_text), loadsAll == true, onLoadsAll)
        }
        key(showsBorders == null) {
            SwitchRow(stringResource(R.string.globe_borders), stringResource(R.string.globe_borders_text), showsBorders == true, onShowsBorders)
        }
    }
}
