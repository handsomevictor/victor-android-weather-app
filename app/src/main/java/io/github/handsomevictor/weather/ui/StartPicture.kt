package io.github.handsomevictor.weather.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The start picture of Android stays until no part of the page [isWaited] for any more. Without this, the app would begin with its
 * tabs and nothing above them.
 */
class StartPicture {
    private var waiting = 0

    val isWaited: Boolean get() = waiting > 0

    fun begin() {
        waiting++
    }

    fun end() {
        waiting--
    }
}

val LocalStartPicture = staticCompositionLocalOf { StartPicture() }

/** For a part of a page that shows nothing at all until [isThere]. Later, when the app is on the screen, it does nothing. */
@Composable
fun StartPictureUntil(isThere: Boolean) {
    val picture = LocalStartPicture.current
    if (isThere) return
    DisposableEffect(picture) {
        picture.begin()
        onDispose { picture.end() }
    }
}
