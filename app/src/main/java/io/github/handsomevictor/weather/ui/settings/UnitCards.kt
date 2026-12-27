package io.github.handsomevictor.weather.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.ui.components.ChoiceCard
import io.github.handsomevictor.weather.ui.theme.LocalUnits

/** In which units the whole app shows its numbers. */
@Composable
fun UnitCards(model: SettingsViewModel = hiltViewModel()) {
    val units = LocalUnits.current
    ChoiceCard(R.string.settings_temperature, TemperatureUnit.entries, units.temperature, { it.choice }, model::setTemperatureUnit)
    ChoiceCard(R.string.settings_wind, WindUnit.entries, units.wind, { it.choice }, model::setWindUnit)
    ChoiceCard(R.string.settings_precipitation, PrecipitationUnit.entries, units.precipitation, { it.choice }, model::setPrecipitationUnit)
}

@get:StringRes
private val TemperatureUnit.choice: Int
    get() = when (this) {
        TemperatureUnit.Celsius -> R.string.settings_celsius
        TemperatureUnit.Fahrenheit -> R.string.settings_fahrenheit
    }

@get:StringRes
private val WindUnit.choice: Int
    get() = when (this) {
        WindUnit.KilometersPerHour -> R.string.settings_kmh
        WindUnit.MetersPerSecond -> R.string.settings_ms
        WindUnit.MilesPerHour -> R.string.settings_mph
    }

@get:StringRes
private val PrecipitationUnit.choice: Int
    get() = when (this) {
        PrecipitationUnit.Millimeters -> R.string.settings_mm
        PrecipitationUnit.Inches -> R.string.settings_inch
    }
