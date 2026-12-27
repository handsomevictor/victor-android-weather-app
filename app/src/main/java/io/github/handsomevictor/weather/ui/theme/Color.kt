package io.github.handsomevictor.weather.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import io.github.handsomevictor.weather.R

/** The design tokens of docs/05-design.md. The values live in res/values/theme_tokens.xml. */
data class AppColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    /** [surface] on the weather page, where the sky shines through a little. */
    val cardOnSky: Color = surface,
    val navBar: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val rain: Color,
    val temperature: Color,
    /** Paler, for days that are only a trend. Not for the use on [divider]. */
    val temperatureTrend: Color,
    /** [temperature] is too light for text on light surfaces. Use this for text. */
    val temperatureText: Color,
    val divider: Color,
    val alertRed: AlertColors,
    val alertOrange: AlertColors,
    val alertYellow: AlertColors,
)

data class AlertColors(val surface: Color, val text: Color)

val LocalAppColors = staticCompositionLocalOf<AppColors> { error("AppTheme is missing") }

@Composable
internal fun appColors(dark: Boolean): AppColors = if (dark) {
    AppColors(
        isDark = true,
        background = colorResource(R.color.dark_background),
        surface = colorResource(R.color.dark_surface),
        cardOnSky = colorResource(R.color.dark_card_on_sky),
        navBar = colorResource(R.color.dark_nav_bar),
        textPrimary = colorResource(R.color.dark_text_primary),
        textSecondary = colorResource(R.color.dark_text_secondary),
        textTertiary = colorResource(R.color.dark_text_tertiary),
        rain = colorResource(R.color.dark_rain),
        temperature = colorResource(R.color.dark_temperature),
        temperatureTrend = colorResource(R.color.dark_temperature_trend),
        temperatureText = colorResource(R.color.dark_temperature_text),
        divider = colorResource(R.color.dark_divider),
        alertRed = AlertColors(colorResource(R.color.dark_alert_red_surface), colorResource(R.color.dark_alert_red_text)),
        alertOrange = AlertColors(colorResource(R.color.dark_alert_orange_surface), colorResource(R.color.dark_alert_orange_text)),
        alertYellow = AlertColors(colorResource(R.color.dark_alert_yellow_surface), colorResource(R.color.dark_alert_yellow_text)),
    )
} else {
    AppColors(
        isDark = false,
        background = colorResource(R.color.light_background),
        surface = colorResource(R.color.light_surface),
        cardOnSky = colorResource(R.color.light_card_on_sky),
        navBar = colorResource(R.color.light_nav_bar),
        textPrimary = colorResource(R.color.light_text_primary),
        textSecondary = colorResource(R.color.light_text_secondary),
        textTertiary = colorResource(R.color.light_text_tertiary),
        rain = colorResource(R.color.light_rain),
        temperature = colorResource(R.color.light_temperature),
        temperatureTrend = colorResource(R.color.light_temperature_trend),
        temperatureText = colorResource(R.color.light_temperature_text),
        divider = colorResource(R.color.light_divider),
        alertRed = AlertColors(colorResource(R.color.light_alert_red_surface), colorResource(R.color.light_alert_red_text)),
        alertOrange = AlertColors(colorResource(R.color.light_alert_orange_surface), colorResource(R.color.light_alert_orange_text)),
        alertYellow = AlertColors(colorResource(R.color.light_alert_yellow_surface), colorResource(R.color.light_alert_yellow_text)),
    )
}

/** Maps the tokens to the roles that Material components read. */
internal fun AppColors.toMaterial(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = rain,
        onPrimary = if (isDark) background else surface,
        primaryContainer = divider,
        onPrimaryContainer = textPrimary,
        secondary = rain,
        onSecondary = if (isDark) background else surface,
        secondaryContainer = divider,
        onSecondaryContainer = textPrimary,
        tertiary = temperatureText,
        onTertiary = if (isDark) background else surface,
        tertiaryContainer = divider,
        onTertiaryContainer = textPrimary,
        background = background,
        onBackground = textPrimary,
        surface = background,
        onSurface = textPrimary,
        surfaceVariant = surface,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = divider,
        outline = textTertiary,
        outlineVariant = divider,
        surfaceBright = surface,
        surfaceDim = background,
        surfaceTint = surface,
        inverseSurface = textPrimary,
        inverseOnSurface = background,
        inversePrimary = surface,
        error = alertRed.text,
        onError = if (isDark) background else surface,
        errorContainer = alertRed.surface,
        onErrorContainer = alertRed.text,
    )
}
