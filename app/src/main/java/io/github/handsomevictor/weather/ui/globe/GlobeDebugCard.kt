package io.github.handsomevictor.weather.ui.globe

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import io.github.handsomevictor.weather.ui.components.outlinedButtonColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

@HiltViewModel
internal class GlobeDebugViewModel @Inject constructor(
    private val settings: GlobeSettings, private val globe: GlobeRepository,
) : ViewModel() {
    /** Null until it is read. Empty is the address in the build. */
    val address: StateFlow<String?> =
        settings.debugAddress.map { it.orEmpty() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The pictures of one address do not belong to another one, so everything that is saved goes away. */
    fun use(address: String) {
        viewModelScope.launch {
            settings.setDebugAddress(address.ifEmpty { null })
            globe.deleteAll()
        }
    }
}

/** Only in debug builds: pictures of the globe from a server on this computer, see docs/globe-setup.md. */
@Composable
internal fun GlobeDebugCard(model: GlobeDebugViewModel = hiltViewModel()) {
    val saved by model.address.collectAsStateWithLifecycle()
    var text by remember(saved) { mutableStateOf(saved.orEmpty()) }
    val address = text.trim()
    val isWrong = address.isNotEmpty() && (address.toHttpUrlOrNull() == null || !address.endsWith("/"))
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.debug_globe), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.debug_globe_address)) }, isError = isWrong,
            supportingText = { Text(stringResource(if (isWrong) R.string.debug_globe_wrong else R.string.debug_globe_text)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false), singleLine = true,
        )
        OutlinedButton({ model.use(address) }, enabled = !isWrong && address != saved, colors = outlinedButtonColors()) {
            Text(stringResource(R.string.debug_globe_use))
        }
    }
}
