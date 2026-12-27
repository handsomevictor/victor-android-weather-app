package io.github.handsomevictor.weather.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat

object AppTheme {
    val colors: AppColors
        @Composable @ReadOnlyComposable get() = LocalAppColors.current
}

/** The pages on the screen that are dark at the top in both themes. While one page goes and another one comes, there can be two. */
@Stable
private class DarkTop {
    var pages by mutableIntStateOf(0)
}

private val LocalDarkTop = staticCompositionLocalOf { DarkTop() }

/** For a page that is dark at the top, also in the light theme: the clock and the other signs of Android are white while it is there. */
@Composable
fun LightSignsAtTheTop() {
    val top = LocalDarkTop.current
    DisposableEffect(top) {
        top.pages++
        onDispose { top.pages-- }
    }
}

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = appColors(dark)
    val scheme = remember(colors) { colors.toMaterial() }
    val reduceMotion = reduceMotion()

    val view = LocalView.current
    val darkTop = remember { DarkTop() }
    (view.context as? Activity)?.window?.let { window ->
        val isTopDark = dark || darkTop.pages > 0
        // In landscape the three buttons can be at the side, beside the page and not on the bar with the tabs.
        val buttons = WindowInsets.navigationBars.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val areBesidePage = buttons.calculateLeftPadding(direction) + buttons.calculateRightPadding(direction) > 0.dp
        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isTopDark
                isAppearanceLightNavigationBars = !(if (areBesidePage) isTopDark else dark)
            }
            // It still has the colour of the start, and is visible for a moment when the phone is turned.
            window.setBackgroundDrawable(colors.background.toArgb().toDrawable())
        }
    }

    // Standard, not expressive: this app is opened many times a day for a few seconds.
    MaterialTheme(colorScheme = scheme, motionScheme = MotionScheme.standard(), shapes = AppShapes, typography = AppTypography) {
        CompositionLocalProvider(
            LocalAppColors provides colors,
            LocalReduceMotion provides reduceMotion,
            LocalDarkTop provides darkTop,
            LocalContentColor provides colors.textPrimary,
            content = content,
        )
    }
}
