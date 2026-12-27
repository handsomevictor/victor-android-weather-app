package io.github.handsomevictor.weather.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.core.FontSize

/** What the user has chosen in the settings. MainActivity provides it. */
val LocalFontSize = compositionLocalOf { FontSize.Standard }

/**
 * Shows [content] with the letters that the user has chosen. The distances stay as they are, and everything that measures a text
 * follows, because it asks the same [Density].
 *
 * Small letters grow more than large ones, as everywhere in Android: a [Density] looks for the curve of its font scale. So it gets the
 * scale of the phone and of the app together, and no size is multiplied here.
 */
@Composable
fun WithFontSize(size: FontSize, content: @Composable () -> Unit) {
    val phone = LocalDensity.current
    val scale = size.scale(phone.fontScale)
    val density = remember(phone, scale) { if (scale == phone.fontScale) phone else Density(phone.density, scale) }
    CompositionLocalProvider(LocalFontSize provides size, LocalDensity provides density, content = content)
}
