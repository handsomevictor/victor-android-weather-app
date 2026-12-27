package io.github.handsomevictor.weather.ui.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect

/** The way back from a page. It works once, because the page is still there while it slides out, and a second tap would go back once more. */
internal class Exit(private val onBack: () -> Unit) {
    var isUsed = false
        private set

    fun leave() {
        if (isUsed) return
        isUsed = true
        onBack()
    }
}

/**
 * A page that is left through its [Exit]. Who opens it again while it still slides out gets the same page from Navigation, with everything that
 * it remembers. It has to begin anew then: otherwise it would still be on its way out, and no tap would do anything.
 */
@Composable
internal fun LeavingPage(onBack: () -> Unit, page: @Composable (Exit) -> Unit) {
    var visit by remember { mutableIntStateOf(0) }
    val back by rememberUpdatedState(onBack)
    key(visit) {
        val exit = remember { Exit { back() } }
        LifecycleStartEffect(exit) {
            if (exit.isUsed) visit++
            onStopOrDispose { }
        }
        page(exit)
    }
}
