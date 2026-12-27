package io.github.handsomevictor.weather.ui.settings

import android.content.res.Resources
import androidx.annotation.RawRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.alerts.Chevron
import io.github.handsomevictor.weather.ui.components.LinkRow
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.navigation.LicenceRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The code of others in the app, sorted by its licence. */
@Composable
fun LibrariesScreen(onOpen: (NavKey) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.libraries_title), onBack) {
        Licence.entries.forEach { licence ->
            SettingsCard(licence.title) {
                LIBRARIES.filter { it.licence == licence }.forEach { LinkRow(it.name, it.url) }
                val title = stringResource(R.string.licence_text)
                if (licence.text == null) {
                    LinkRow(title, licence.url)
                } else {
                    // Several licences have this line.
                    SettingsRow(title, onClick = { onOpen(LicenceRoute(licence)) }) { Chevron(licence.title) }
                }
            }
        }
    }
}

/** The whole text of a licence. */
@Composable
fun LicenceScreen(licence: Licence, onBack: () -> Unit) {
    val resources = LocalResources.current
    val paragraphs by produceState(emptyList<String>(), licence) {
        value = withContext(Dispatchers.IO) { licence.text?.let(resources::paragraphs).orEmpty() }
    }
    SettingsPage(licence.title, onBack) {
        paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** The files have short lines for a terminal. A phone makes its own lines. */
private fun Resources.paragraphs(@RawRes file: Int): List<String> = openRawResource(file).bufferedReader().use { it.readText() }
    .split(Regex("\\n\\s*\\n")).map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }
