package io.github.handsomevictor.weather.core

import android.app.UiModeManager
import android.content.Context

/**
 * Like the phone, light or dark. Android keeps the choice as well, so that the splash screen and the first frame
 * already have the right colours. The widgets belong to the home screen, they always look like the phone.
 */
enum class ThemeChoice(private val nightMode: Int) {
    /** For one app, "auto" means to follow the phone. */
    System(UiModeManager.MODE_NIGHT_AUTO),
    Light(UiModeManager.MODE_NIGHT_NO),
    Dark(UiModeManager.MODE_NIGHT_YES),
    ;

    fun apply(context: Context) = context.getSystemService(UiModeManager::class.java).setApplicationNightMode(nightMode)
}
