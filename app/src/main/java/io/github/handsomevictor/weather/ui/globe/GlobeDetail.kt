package io.github.handsomevictor.weather.ui.globe

import android.graphics.ImageDecoder
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import java.io.File
import kotlinx.coroutines.flow.collectLatest

/**
 * The picture on the screen once more, with a value every 0.1 degrees instead of 0.25. There is at most one in the memory, because it needs
 * 6.5 MB.
 *
 * @param file the name of the usual picture, which it takes the place of.
 */
internal data class DetailedPicture(val file: String, val picture: GlobePicture) {
    companion object {
        /** From this zoom on, the usual pictures look soft, and more detail can be seen. A double tap is enough. */
        const val CLOSE = 1.9

        fun decode(file: File): GlobePicture =
            GlobePicture.decode(ImageDecoder.createSource(file), GlobePicture.DETAILED_WIDTH, GlobePicture.DETAILED_HEIGHT)
    }
}

/** @param share how much of it can be seen, from 0 to 1. The rest is the usual picture. */
internal class ShownDetail(val detailed: DetailedPicture, val share: Float)

/** The detail comes softly when it is loaded, and goes when the user zooms out. The whole globe always has the same colours. */
@Composable
internal fun rememberDetail(pictures: State<LoadedPictures>, motion: GlobeMotion): () -> ShownDetail? {
    val reduceMotion = LocalReduceMotion.current
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val share = remember { Animatable(0f) }
    var shown by remember { mutableStateOf<DetailedPicture?>(null) }
    LaunchedEffect(pictures, reduceMotion, fade) {
        snapshotFlow { pictures.value.detailed }.collectLatest { new ->
            if (new != shown) share.snapTo(0f)
            shown = new
            if (reduceMotion) share.snapTo(1f) else share.animateTo(1f, fade)
        }
    }
    return remember(motion) {
        {
            val closeness = ((motion.camera.zoom - FAR) / (DetailedPicture.CLOSE - FAR)).toFloat().coerceIn(0f, 1f)
            shown?.takeIf { closeness > 0 }?.let { ShownDetail(it, share.value * closeness) }
        }
    }
}

private const val FAR = 1.3
