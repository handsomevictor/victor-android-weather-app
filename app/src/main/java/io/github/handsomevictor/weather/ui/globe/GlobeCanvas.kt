package io.github.handsomevictor.weather.ui.globe

import android.content.res.Resources
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.ui.theme.AppTheme

/**
 * The globe itself. It is drawn again when something on it has changed, and only then. Turning it composes and measures nothing.
 *
 * @param room where the labels of the [markers] can be.
 * @param chosen the place that the sheet is about.
 * @param onChoose gets null when the finger was next to the globe.
 */
@Composable
internal fun GlobeCanvas(
    motion: GlobeMotion,
    time: GlobeTime,
    scenes: List<GlobeScene>,
    lines: State<GlobeLines?>,
    pictures: State<LoadedPictures>,
    units: Units,
    markers: GlobeMarkers,
    room: () -> LabelRoom,
    chosen: GeoPoint?,
    reader: GlobeReader,
    onChoose: (GlobeTarget?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = globeColors()
    val accent = AppTheme.colors.rain
    val currentMarkers by rememberUpdatedState(markers)
    val currentOnChoose by rememberUpdatedState(onChoose)
    val touch = remember(motion) { GlobeTouch(motion, { currentMarkers }, room) { currentOnChoose(it) } }
    LaunchedEffect(chosen) { touch.forget() }
    val currentChosen by rememberUpdatedState(chosen)
    val ring = { touch.touched ?: currentChosen }
    val labels = rememberLabelFades(motion, markers, room, ring)
    val shownLabels = { motion.view?.let { currentMarkers.shown(it, labels, room(), ring()) }.orEmpty() }
    touch.labels = shownLabels
    val detail = rememberDetail(pictures, motion)
    val resources = LocalResources.current

    Spacer(
        modifier.fillMaxSize()
            // On a screen that can change its speed. It only counts while something moves.
            .preferredFrameRate(FrameRateCategory.High)
            .semantics {
                contentDescription = resources.getString(R.string.globe_name)
                stateDescription = reader.describe(motion.rested.center, time.step)
                role = Role.Image
                onClick(resources.getString(R.string.globe_weather_in_center)) { currentOnChoose(GlobeTarget(motion.camera.center)); true }
                customActions = motion.actions(resources)
                this[DrawnGlobeKey] = { motion.window?.let { DrawnGlobe(it, shownLabels()) } }
            }
            .pointerInput(motion, touch) { detectGlobeGestures(motion, touch) }
            .drawBehind {
                val view = motion.view ?: return@drawBehind
                val coast = lines.value ?: return@drawBehind
                val opened = pictures.value.opened
                val now = time.seconds
                val detailed = detail()
                for (scene in scenes) {
                    with(scene.painter) { draw(view, coast, scene.values(now, opened, detailed), scene.colorful.value, scene.opacity.value, density) }
                }
                // The same number as the colour below it, also while the time runs.
                val values = scenes.last().run { if (layer == GlobeLayer.Temperature) values(now, opened, detailed) else null }
                fun numberAt(point: GeoPoint) =
                    values?.let { scenes.last().pictures?.scale?.valueAt(it.shareAt(point)) }?.let { formatTemperature(it, units.temperature) }
                with(markers) { draw(view, labels, room(), ring(), ::numberAt) }
                ring()?.let { drawChosenPoint(view, it, colors, accent) }
            },
    )
}

/** For people who cannot turn the globe with a finger, because a screen reader needs the gestures. */
private fun GlobeMotion.actions(resources: Resources): List<CustomAccessibilityAction> {
    fun action(label: Int, move: () -> Unit) = CustomAccessibilityAction(resources.getString(label)) { move(); true }
    return listOf(
        action(R.string.globe_turn_west) { look(east = -1, north = 0) },
        action(R.string.globe_turn_east) { look(east = 1, north = 0) },
        action(R.string.globe_turn_north) { look(east = 0, north = 1) },
        action(R.string.globe_turn_south) { look(east = 0, north = -1) },
        action(R.string.globe_zoom_in) { zoomBy(2.0) },
        action(R.string.globe_zoom_out) { zoomBy(0.5) },
    )
}

/** @param spoken the same for a screen reader, which would spell the units. */
@Immutable
internal data class SpokenText(val text: String, val spoken: String)

/** Says in words what the colours show. */
internal class GlobeReader(
    private val texts: GlobeTexts,
    private val resources: Resources,
    private val layer: GlobeLayer,
    private val pictures: GlobePictures?,
    private val loaded: State<LoadedPictures>,
    private val units: Units,
) {
    /** Null when the picture is not there. */
    private fun valueAt(point: GeoPoint, step: Int): Double? {
        val frame = pictures?.frames?.getOrNull(step) ?: return null
        val picture = loaded.value.run { detailed?.takeIf { it.file == frame.file }?.picture ?: opened[frame.file] } ?: return null
        return pictures.scale.valueAt(picture.shareAt(point))
    }

    /** "Centre: 48.9° N, 2.3° E, 7°", for a screen reader. */
    fun describe(center: GeoPoint, step: Int): String {
        val place = texts.coordinates(center, digits = 1)
        val value = valueAt(center, step) ?: return resources.getString(R.string.globe_center, place)
        return resources.getString(R.string.globe_center_value, place, texts.value(layer, value, units, isSpoken = true))
    }

    /** "On the globe · Dec 25 15:00: 7°". Null when the picture is not there. */
    fun sentenceAbout(point: GeoPoint, step: Int): SpokenText? {
        val value = valueAt(point, step) ?: return null
        val time = texts.time(pictures ?: return null, step, layer)
        fun sentence(isSpoken: Boolean) =
            resources.getString(R.string.globe_point_on_map, time, texts.value(layer, value, units, isSpoken))
        return SpokenText(sentence(isSpoken = false), sentence(isSpoken = true))
    }
}

/** Turns taps into places. */
private class GlobeTouch(
    private val motion: GlobeMotion,
    private val markers: () -> GlobeMarkers,
    private val room: () -> LabelRoom,
    private val onChoose: (GlobeTarget?) -> Unit,
) : GlobeTaps {
    private var target: GlobeTarget? = null

    /** Where the finger was, until the page knows it. It is marked at once, although there can be a second tap. */
    var touched by mutableStateOf<GeoPoint?>(null)
        private set

    fun forget() {
        touched = null
    }

    /** Those on the screen. A finger on a label means its place. */
    var labels: () -> List<ShownLabel> = { emptyList() }

    override fun onTouched(at: Offset) {
        target = motion.view?.let { markers().targetAt(at, it, room(), labels()) } ?: motion.placeAt(at)?.let { GlobeTarget(it) }
        touched = target?.point
    }

    override fun onTouchedByMistake() = forget()

    /** What was there when the finger came. In the meantime the ring has pushed the labels away. */
    override fun onChosen(at: Offset) = onChoose(target)
}
