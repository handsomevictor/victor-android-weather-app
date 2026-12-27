package io.github.handsomevictor.weather.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion

/** How far the light has moved over the screen, from 0 to 1. Null when nothing may move. */
private val LocalShimmer = compositionLocalOf<State<Float>?> { null }

/** While it is [enabled], all [SkeletonBlock]s inside get the same light, so that it passes over the screen as one. */
@Composable
fun Shimmer(enabled: Boolean, content: @Composable () -> Unit) {
    val phase = if (!enabled || LocalReduceMotion.current) {
        null
    } else {
        rememberInfiniteTransition(label = "shimmer")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(durationMillis = 1_200, easing = LinearEasing)), label = "shimmer")
    }
    CompositionLocalProvider(LocalShimmer provides phase, content = content)
}

/** Stands where a text will be. */
@Composable
fun SkeletonBlock(width: Dp, height: Dp, modifier: Modifier = Modifier, color: Color = AppTheme.colors.divider) {
    val phase = LocalShimmer.current
    val light = lerp(color, AppTheme.colors.textTertiary, 0.25f)
    val screen = LocalWindowInfo.current.containerSize.width
    var left by remember { mutableFloatStateOf(0f) }
    Spacer(
        modifier.size(width, height).onPlaced { left = it.positionInWindow().x }.drawWithCache {
            val radius = CornerRadius(minOf(size.height / 2, 8.dp.toPx()))
            val band = BAND.toPx()
            onDrawBehind {
                if (phase == null) {
                    drawRoundRect(color, cornerRadius = radius)
                } else {
                    val start = phase.value * (screen + band) - band - left
                    drawRoundRect(Brush.linearGradient(listOf(color, light, color), Offset(start, 0f), Offset(start + band, 0f)), cornerRadius = radius)
                }
            }
        },
    )
}

private val BAND = 180.dp
