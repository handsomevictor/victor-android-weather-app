package io.github.handsomevictor.weather.ui.components

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import io.github.handsomevictor.weather.ui.theme.AppTheme

/**
 * The colours of a button that sometimes cannot be used. Material fades it to 38 % then, and its words become hard to read.
 * Here it turns grey instead, and the words are as readable as all others.
 */
@Composable
fun filledButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(disabledContainerColor = AppTheme.colors.divider, disabledContentColor = AppTheme.colors.textSecondary)

/** The same for a button that is only an outline. */
@Composable
fun outlinedButtonColors(): ButtonColors = ButtonDefaults.outlinedButtonColors(disabledContentColor = AppTheme.colors.textTertiary)
