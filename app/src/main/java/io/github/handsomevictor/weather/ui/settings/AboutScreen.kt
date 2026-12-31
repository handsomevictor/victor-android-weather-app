package io.github.handsomevictor.weather.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.alerts.Chevron
import io.github.handsomevictor.weather.ui.components.LinkRow
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.navigation.LibrariesRoute
import io.github.handsomevictor.weather.ui.navigation.LicenceRoute
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle

/** Which version it is, what happens with the position, and whose work the app contains. */
@Composable
fun AboutScreen(onOpen: (NavKey) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.about_title), onBack) {
        SettingsCard(stringResource(R.string.app_name)) {
            SettingsRow(stringResource(R.string.about_version), BuildConfig.VERSION_NAME)
            LinkRow(stringResource(R.string.about_code), "https://github.com/handsomevictor/victor-android-weather-app")
            SettingsRow(stringResource(R.string.about_licence), Licence.Apache.title, onClick = { onOpen(LicenceRoute(Licence.Apache)) }) {
                Chevron()
            }
            SettingsRow(stringResource(R.string.libraries_title), stringResource(R.string.libraries_text), { onOpen(LibrariesRoute) }) {
                Chevron()
            }
        }
        SettingsCard(stringResource(R.string.about_privacy)) { Words(R.string.about_privacy_text) }
        Text(
            stringResource(R.string.sources_title), Modifier.padding(top = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.sectionTitle,
        )
        DATA_SOURCES.forEach { source ->
            SettingsCard(stringResource(source.title)) {
                Words(source.text)
                source.words?.let { Words(it) }
                source.links.forEach { LinkRow(stringResource(it.title), it.url) }
            }
        }
    }
}

@Composable
private fun Words(@StringRes text: Int) {
    Text(
        stringResource(text), Modifier.padding(horizontal = Dimens.cardPadding, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
    )
}
