package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.floor

/** One layer of one forecast on a whole globe. */
@Stable
internal class GlobeScene(val layer: GlobeLayer, val pictures: GlobePictures?, val colors: GlobeColors) {
    val painter = GlobePainter(colors, pictures?.let { colors.ramp(layer, it.scale) })

    /** Below 1 while it appears over the scene before. */
    val opacity = Animatable(1f)

    /** How much of the weather can be seen. 0 is a globe with coast lines only. */
    val colorful = Animatable(0f)

    fun values(seconds: Double, opened: Map<String, GlobePicture>): GlobeValues? = pictures?.valuesAt(seconds, opened)
}

/** The two pictures around this moment. Null when none of them is there. When only one is there, it fades with the time. */
internal fun GlobePictures.valuesAt(seconds: Double, opened: Map<String, GlobePicture>): GlobeValues? {
    val position = positionAt(seconds)
    val index = floor(position + ROUNDING).toInt()
    val part = (position - index).toFloat()
    val before = opened[frames[index].file]
    if (part < ROUNDING) return before?.let { GlobeValues(it, 1f, null, 0f) }
    val after = frames.getOrNull(index + 1)?.let { opened[it.file] }
    return when {
        before != null -> GlobeValues(before, 1 - part, after, part)
        after != null -> GlobeValues(after, part, null, 0f)
        else -> null
    }
}

/** The way from a time to a position and back is not exact in the last digit. */
private const val ROUNDING = 1e-4

/**
 * What is drawn, from below to above. Usually it is one scene. When the user changes the layer, or when there is a new forecast, the
 * new one appears over the old one.
 */
@Composable
internal fun rememberGlobeScenes(
    layer: GlobeLayer, pictures: GlobePictures?, colors: GlobeColors, time: GlobeTime, loaded: State<LoadedPictures>,
): List<GlobeScene> {
    val reduceMotion = LocalReduceMotion.current
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val scenes = remember { mutableStateListOf(GlobeScene(layer, pictures, colors)) }

    LaunchedEffect(layer, pictures, colors) {
        val old = scenes.last()
        if (old.layer == layer && old.pictures == pictures && old.colors === colors) return@LaunchedEffect
        val new = GlobeScene(layer, pictures, colors)
        if (old.pictures != null && old.layer == layer && pictures != null) {
            // The user has not asked for the new forecast. The old one stays until there is something to see.
            snapshotFlow { new.values(time.seconds, loaded.value.opened) }.first { it != null }
            new.colorful.snapTo(1f)
        }
        // Without pictures both look the same.
        if (!reduceMotion && old.pictures != null) {
            new.opacity.snapTo(0f)
            scenes += new
            new.opacity.animateTo(1f, fade)
        } else {
            scenes += new
        }
        scenes.removeAll { it !== new }
    }

    val scene = scenes.last()
    LaunchedEffect(scene, reduceMotion) {
        snapshotFlow { scene.values(time.seconds, loaded.value.opened) != null }.distinctUntilChanged().map { if (it) 1f else 0f }
            .collectLatest { if (reduceMotion) scene.colorful.snapTo(it) else scene.colorful.animateTo(it, fade) }
    }
    return scenes
}
