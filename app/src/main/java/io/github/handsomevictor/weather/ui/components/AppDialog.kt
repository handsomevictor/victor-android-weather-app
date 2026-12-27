package io.github.handsomevictor.weather.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity

/**
 * A dialog whose letters are as large as those of the page. It is a window of its own, and Compose gives every new window the font
 * size of the phone, without the one from the settings of the app. So this is the only place that may open one.
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
) {
    val page = LocalDensity.current
    fun asOnPage(part: @Composable () -> Unit) = @Composable { CompositionLocalProvider(LocalDensity provides page, content = part) }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = asOnPage(confirmButton),
        dismissButton = dismissButton?.let(::asOnPage),
        title = asOnPage(title),
        text = asOnPage(text),
    )
}
