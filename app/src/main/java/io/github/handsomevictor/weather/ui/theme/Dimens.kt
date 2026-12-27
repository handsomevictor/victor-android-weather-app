package io.github.handsomevictor.weather.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object Dimens {
    val pagePadding = 16.dp
    val cardGap = 12.dp
    val cardPadding = 14.dp
    val cardCorner = 20.dp
    val touchTarget = 48.dp
    val navBarHeight = 60.dp
}

internal val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(Dimens.cardCorner),
    extraLarge = RoundedCornerShape(28.dp),
)
