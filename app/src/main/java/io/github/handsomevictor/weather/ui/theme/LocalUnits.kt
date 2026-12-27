package io.github.handsomevictor.weather.ui.theme

import androidx.compose.runtime.compositionLocalOf
import io.github.handsomevictor.weather.core.Units

/** In which units the user wants to read. MainActivity provides the choice from the settings. */
val LocalUnits = compositionLocalOf { Units() }
