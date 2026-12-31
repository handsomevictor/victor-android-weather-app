package io.github.handsomevictor.weather.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** System font. Tabular figures everywhere, so changing numbers never shift their neighbours. */
private fun style(size: TextUnit, weight: FontWeight, lineHeight: TextUnit = 1.4.em, letterSpacing: TextUnit = 0.sp) =
    TextStyle(fontSize = size, fontWeight = weight, lineHeight = lineHeight, letterSpacing = letterSpacing, fontFeatureSettings = "tnum")

internal val AppTypography = Typography(
    displayLarge = style(88.sp, FontWeight.Light, lineHeight = 1.em, letterSpacing = (-3).sp),
    displayMedium = style(44.sp, FontWeight.Light, lineHeight = 1.1.em, letterSpacing = (-1).sp),
    displaySmall = style(32.sp, FontWeight.Light, lineHeight = 1.15.em),
    headlineLarge = style(28.sp, FontWeight.Normal),
    headlineMedium = style(24.sp, FontWeight.Medium),
    headlineSmall = style(20.sp, FontWeight.SemiBold),
    titleLarge = style(20.sp, FontWeight.SemiBold),
    titleMedium = style(18.sp, FontWeight.Medium),
    titleSmall = style(16.sp, FontWeight.Medium),
    bodyLarge = style(16.sp, FontWeight.Normal, lineHeight = 1.5.em),
    bodyMedium = style(14.sp, FontWeight.Normal, lineHeight = 1.5.em),
    bodySmall = style(13.sp, FontWeight.Normal, lineHeight = 1.5.em),
    labelLarge = style(14.sp, FontWeight.Medium),
    labelMedium = style(12.sp, FontWeight.Normal),
    labelSmall = style(11.sp, FontWeight.Normal),
)

/** The title of a card or of a part of a page. In the colour of the text: it must stand out from the texts below it, which are nearly as large. */
val Typography.sectionTitle: TextStyle get() = titleSmall.copy(fontWeight = FontWeight.Bold)
