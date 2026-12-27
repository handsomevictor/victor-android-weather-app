package io.github.handsomevictor.weather.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.AppLanguage
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.ThemeChoice
import io.github.handsomevictor.weather.ui.alerts.AlertSettingsCard
import io.github.handsomevictor.weather.ui.alerts.Chevron
import io.github.handsomevictor.weather.ui.components.ChoiceCard
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.SwitchRow
import io.github.handsomevictor.weather.ui.globe.GlobeSettingsCard
import io.github.handsomevictor.weather.ui.navigation.AboutRoute
import io.github.handsomevictor.weather.ui.navigation.AlertDebugRoute
import io.github.handsomevictor.weather.ui.navigation.DebugRoute
import io.github.handsomevictor.weather.ui.navigation.SkyGalleryRoute
import io.github.handsomevictor.weather.ui.navigation.UpdateRoute
import io.github.handsomevictor.weather.ui.navigation.WidgetGalleryRoute
import io.github.handsomevictor.weather.ui.navigation.WidgetSettingsRoute
import io.github.handsomevictor.weather.ui.theme.LocalFontSize
import io.github.handsomevictor.weather.ui.update.UpdatesCard

/**
 * One composable for each card. What is opened again and again is at the top. Below it is what most people choose once:
 * the language is not the first of them, because the page of the weather has a button for it. Rare things are at the end.
 */
@Composable
fun SettingsScreen(onOpen: (NavKey) -> Unit) {
    val above: @Composable ColumnScope.() -> Unit = {
        WidgetsCard(onOpen)
        AlertSettingsCard(onOpen)
        UnitCards()
        ThemeCard()
    }
    SettingsPage(stringResource(R.string.tab_settings), onBack = null, above) {
        FontSizeCard()
        SkyCard()
        LanguageCard()
        GlobeSettingsCard()
        MeteoFranceKeyCard(onOpen)
        UpdatesCard(onOpen = { onOpen(UpdateRoute) })
        AboutCard(onOpen)
        if (BuildConfig.DEBUG) {
            TextButton(onClick = { onOpen(DebugRoute) }) { Text(stringResource(R.string.debug_title)) }
            TextButton(onClick = { onOpen(WidgetGalleryRoute) }) { Text(stringResource(R.string.gallery_title)) }
            TextButton(onClick = { onOpen(SkyGalleryRoute) }) { Text(stringResource(R.string.sky_debug_title)) }
            TextButton(onClick = { onOpen(AlertDebugRoute) }) { Text(stringResource(R.string.alert_debug_title)) }
        }
    }
}

@Composable
private fun LanguageCard() {
    val context = LocalContext.current
    // Read again when the language changes, also when it was changed in the system settings.
    val language = remember(LocalConfiguration.current) { AppLanguage.current(context) }
    ChoiceCard(
        title = R.string.settings_language,
        options = AppLanguage.entries,
        selected = language,
        label = { it.label },
        onSelect = { it.apply(context) },
    )
}

@Composable
private fun ThemeCard(model: SettingsViewModel = hiltViewModel()) {
    val theme by model.theme.collectAsStateWithLifecycle()
    ChoiceCard(R.string.settings_theme, ThemeChoice.entries, theme, { it.label }, model::setTheme, note = R.string.settings_theme_note)
}

@Composable
private fun SkyCard(model: SettingsViewModel = hiltViewModel()) {
    val showsSky by model.showsSky.collectAsStateWithLifecycle()
    SettingsCard(stringResource(R.string.settings_weather_page)) {
        SwitchRow(stringResource(R.string.settings_sky), stringResource(R.string.settings_sky_text), showsSky, model::setShowsSky)
    }
}

@Composable
private fun FontSizeCard(model: SettingsViewModel = hiltViewModel()) {
    ChoiceCard(
        title = R.string.settings_font_size,
        options = FontSize.entries,
        selected = LocalFontSize.current,
        label = { it.label },
        onSelect = model::setFontSize,
        note = R.string.settings_font_size_note,
    )
}

@Composable
private fun WidgetsCard(onOpen: (NavKey) -> Unit) {
    SettingsCard(stringResource(R.string.widgets_title)) {
        SettingsRow(stringResource(R.string.settings_widgets), stringResource(R.string.settings_widgets_text), onClick = { onOpen(WidgetSettingsRoute) }) {
            Chevron()
        }
    }
}

@Composable
private fun AboutCard(onOpen: (NavKey) -> Unit) {
    SettingsCard(stringResource(R.string.app_name)) {
        SettingsRow(stringResource(R.string.about_title), stringResource(R.string.about_text), onClick = { onOpen(AboutRoute) }) {
            Chevron()
        }
    }
}

@get:StringRes
private val ThemeChoice.label: Int
    get() = when (this) {
        ThemeChoice.System -> R.string.language_system
        ThemeChoice.Light -> R.string.settings_light
        ThemeChoice.Dark -> R.string.settings_dark
    }

@get:StringRes
private val FontSize.label: Int
    get() = when (this) {
        FontSize.Small -> R.string.settings_font_small
        FontSize.Standard -> R.string.settings_font_standard
        FontSize.Large -> R.string.settings_font_large
        FontSize.VeryLarge -> R.string.settings_font_very_large
    }

@get:StringRes
private val AppLanguage.label: Int
    get() = when (this) {
        AppLanguage.System -> R.string.language_system
        AppLanguage.Chinese -> R.string.language_chinese
        AppLanguage.English -> R.string.language_english
    }
