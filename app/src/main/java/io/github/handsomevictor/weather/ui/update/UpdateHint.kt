package io.github.handsomevictor.weather.ui.update

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.theme.AppTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Tells the other pages about a new version. The app never sends a notification about it. */
@HiltViewModel
class UpdateHintViewModel @Inject constructor(updates: UpdateRepository) : ViewModel() {
    val newVersion: StateFlow<AppVersion?> =
        updates.lastCheck.map { it?.newest?.version }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** The tab that leads to a new version. */
@Composable
fun tabWithNews(model: UpdateHintViewModel = hiltViewModel()): Tab? {
    val version by model.newVersion.collectAsStateWithLifecycle()
    return Tab.Settings.takeIf { version != null }
}

/** The way to the update page, for the settings. */
@Composable
fun UpdatesCard(onOpen: () -> Unit, model: UpdateHintViewModel = hiltViewModel()) {
    val version by model.newVersion.collectAsStateWithLifecycle()
    UpdatesCard(version, BuildConfig.VERSION_NAME, onOpen)
}

@Composable
fun UpdatesCard(newVersion: AppVersion?, installed: String, onOpen: () -> Unit) {
    SettingsCard(stringResource(R.string.updates_card)) {
        val text = when (newVersion) {
            null -> stringResource(R.string.updates_installed, installed)
            else -> stringResource(R.string.updates_available, newVersion.toString())
        }
        SettingsRow(stringResource(R.string.updates_title), text, onOpen) {
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(20.dp), AppTheme.colors.textSecondary)
        }
    }
}
