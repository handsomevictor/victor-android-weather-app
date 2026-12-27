package io.github.handsomevictor.weather.ui.settings

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.SavedSecret
import io.github.handsomevictor.weather.data.repo.KeyAnswer
import io.github.handsomevictor.weather.data.repo.MeteoFranceApi
import io.github.handsomevictor.weather.ui.alerts.Chevron
import io.github.handsomevictor.weather.ui.components.AppDialog
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.filledButtonColors
import io.github.handsomevictor.weather.ui.components.openWebPage
import io.github.handsomevictor.weather.ui.components.outlinedButtonColors
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.navigation.MeteoFranceKeyRoute
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The line on the first page of the settings. It never says that something is missing. */
@Composable
fun MeteoFranceKeyCard(onOpen: (NavKey) -> Unit) {
    SettingsCard(stringResource(R.string.key_title)) {
        SettingsRow(
            stringResource(R.string.key_yours), stringResource(R.string.key_row_text), onClick = { onOpen(MeteoFranceKeyRoute) },
        ) { Chevron() }
    }
}

@Composable
fun MeteoFranceKeyScreen(onBack: () -> Unit, model: MeteoFranceKeyViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    MeteoFranceKeyScreen(state, onBack, model::save, model::test, model::delete)
}

/** Add, test and delete the optional key. @param state null until the saved key was read, which takes a moment. */
@Composable
fun MeteoFranceKeyScreen(
    state: KeyPageState?,
    onBack: () -> Unit,
    onSave: (pasted: String, onSaved: () -> Unit) -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
) {
    SettingsPage(stringResource(R.string.key_title), onBack) {
        SettingsCard(stringResource(R.string.key_optional)) { Paragraph(stringResource(R.string.key_optional_text)) }
        if (state != null) {
            KeyCard(state, onSave, onDelete)
            if (state.saved == SavedSecret.Readable) ResultCard(state, onTest)
            HowToCard()
        }
    }
}

@Composable
private fun KeyCard(state: KeyPageState, onSave: (String, () -> Unit) -> Unit, onDelete: () -> Unit) {
    // Not saveable: Android would keep a copy of the key outside of the app.
    val field = remember { TextFieldState() }
    val focus = LocalFocusManager.current
    val save = {
        onSave(field.text.toString()) {
            field.clearText()
            // Without the keyboard there is room for the results.
            focus.clearFocus()
        }
    }
    SettingsCard(stringResource(R.string.key_yours)) {
        if (state.saved != SavedSecret.None) SavedRow(state, onDelete)
        Column(Modifier.padding(horizontal = Dimens.cardPadding, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
            OutlinedSecureTextField(
                state = field,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(if (state.saved == SavedSecret.None) R.string.key_field else R.string.key_field_replace)) },
                supportingText = {
                    val text = when (state.problem) {
                        KeyProblem.NotAKey -> R.string.key_not_a_key
                        KeyProblem.NotSaved -> R.string.key_not_saved
                        null -> R.string.key_private
                    }
                    Text(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                },
                isError = state.problem != null,
                // The keyboard must not learn it.
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done,
                ),
                onKeyboardAction = { if (field.text.isNotEmpty()) save() },
                shape = MaterialTheme.shapes.small,
            )
            Button(save, enabled = field.text.isNotEmpty(), colors = filledButtonColors()) {
                Text(stringResource(R.string.key_save), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SavedRow(state: KeyPageState, onDelete: () -> Unit) {
    var isAsking by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val format = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMd"), locale)
    val expiry = state.expiry?.let { format.format(it.atZone(ZoneId.systemDefault())) }
    val text = when {
        state.saved == SavedSecret.Unreadable -> stringResource(R.string.key_unreadable)
        expiry == null -> stringResource(R.string.key_saved)
        state.isExpired -> stringResource(R.string.key_expired, expiry)
        else -> stringResource(R.string.key_saved_until, expiry)
    }
    SettingsRow(text) { TextButton(onClick = { isAsking = true }) { Text(stringResource(R.string.key_delete)) } }
    if (isAsking) {
        AppDialog(
            onDismissRequest = { isAsking = false },
            title = { Text(stringResource(R.string.key_delete_title)) },
            text = { Text(stringResource(R.string.key_delete_text)) },
            confirmButton = {
                TextButton(onClick = { isAsking = false; onDelete() }) { Text(stringResource(R.string.key_delete)) }
            },
            dismissButton = { TextButton(onClick = { isAsking = false }) { Text(stringResource(R.string.key_keep)) } },
        )
    }
}

@Composable
private fun ResultCard(state: KeyPageState, onTest: () -> Unit) {
    SettingsCard(stringResource(R.string.key_result), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        for (api in MeteoFranceApi.entries) {
            val answer = state.answers[api]
            val text = answer?.text ?: if (state.isTesting) R.string.key_testing else R.string.key_untested
            SettingsRow(stringResource(api.label), stringResource(text)) {
                // The sentence says the same, so they need no description.
                when (answer) {
                    KeyAnswer.Accepted ->
                        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
                    KeyAnswer.Invalid, KeyAnswer.NotSubscribed ->
                        Icon(painterResource(R.drawable.ic_close), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
                    else -> Unit
                }
            }
        }
        OutlinedButton(
            onTest, Modifier.padding(horizontal = Dimens.cardPadding, vertical = 4.dp),
            enabled = !state.isTesting, colors = outlinedButtonColors(),
        ) {
            Text(stringResource(if (state.isTesting) R.string.key_testing else R.string.key_test), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun HowToCard() {
    val context = LocalContext.current
    val address = stringResource(R.string.key_portal_address)
    SettingsCard(stringResource(R.string.key_how)) {
        for (step in listOf(R.string.key_step_1, R.string.key_step_2, R.string.key_step_3)) Paragraph(stringResource(step))
        // The address is there to read, for a phone without a browser.
        val shown = address.withBreaksInLongNames()
        SettingsRow(stringResource(R.string.key_portal), shown, onClick = { context.openWebPage("https://$address") }) { Chevron() }
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(text, Modifier.padding(horizontal = Dimens.cardPadding, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
}

@get:StringRes
private val MeteoFranceApi.label: Int
    get() = when (this) {
        MeteoFranceApi.Vigilance -> R.string.key_api_vigilance
        MeteoFranceApi.Observations -> R.string.key_api_observations
    }

@get:StringRes
private val KeyAnswer.text: Int
    get() = when (this) {
        KeyAnswer.Accepted -> R.string.key_accepted
        KeyAnswer.Invalid -> R.string.key_invalid
        KeyAnswer.NotSubscribed -> R.string.key_not_subscribed
        KeyAnswer.NoConnection -> R.string.key_no_connection
        KeyAnswer.Unreachable -> R.string.key_unreachable
        KeyAnswer.SourceError -> R.string.key_source_error
        KeyAnswer.Paused -> R.string.key_paused
    }
