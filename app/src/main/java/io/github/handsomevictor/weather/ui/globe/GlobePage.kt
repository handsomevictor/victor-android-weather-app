package io.github.handsomevictor.weather.ui.globe

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.domain.globe.wrapped
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.Instant
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** What the user has done on the page. It stays when the user visits another tab, and when the phone is turned. */
@Stable
internal class GlobePage(val motion: GlobeMotion, val time: GlobeTime, layer: GlobeLayer, firstHome: GlobeCamera) {
    // Its first value has another name. Otherwise [isAway] would compare with that one for ever.
    private var home by mutableStateOf(firstHome)
    var layer by mutableStateOf(layer)

    /** The pictures of the [layer]. Null without a forecast. */
    var pictures by mutableStateOf<GlobePictures?>(null)
        private set

    /** The picture for this moment, or the nearest one when that one cannot come. */
    var now by mutableIntStateOf(0)
        private set

    /** The time of the picture for [now], when it is not the right one. */
    private var instead by mutableStateOf<Instant?>(null)

    /** What the globe shows. Null for this moment. */
    val shown: Instant? get() = if (time.isNow) instead else pictures?.frames?.getOrNull(time.step)?.valid

    /** The page has to say that this is not the picture for this moment. */
    val isInstead: Boolean get() = time.isNow && instead != null

    /** What the controls cover. Only drawing reads it, like the [sheet]. */
    var controls by mutableStateOf(LabelRoom.Endless)

    /** What the sheet covers now, and what it covers when it does not move any more. Null when there is none. */
    var sheet by mutableStateOf<Rect?>(null)
    var openSheet by mutableStateOf<Rect?>(null)

    /** Where labels can be on the globe. While a sheet comes, they make room for it before it is there. */
    val labelRoom: LabelRoom get() = controls + sheet + openSheet

    val isAway by derivedStateOf { motion.rested.isAwayFrom(home) }

    /**
     * Called while the page is composed, before anything reads the time. So the first frame already shows the right one.
     * Returns the pictures of the layer.
     *
     * @param index which picture is shown for this moment. Usually the one that [GlobePictures.indexAt] says.
     */
    fun show(forecast: GlobeForecast?, now: Instant, index: Int? = null): GlobePictures? {
        val pictures = forecast?.layers?.getValue(layer)
        val right = pictures?.indexAt(now, layer) ?: 0
        this.now = index ?: right
        this.pictures = pictures
        instead = if (this.now == right) null else pictures?.frames?.get(this.now)?.valid
        if (pictures != null) time.show(pictures, this.now)
        return pictures
    }

    /** When the phone is found, the globe goes there. But not when the user looks at something else. */
    fun moveHome(new: GlobeCamera) {
        val follows = !isAway
        if (new == home) return
        home = new
        if (follows) motion.moveTo(new)
    }

    fun goHome() = motion.moveTo(home)

    /** What the user looks at. */
    fun look(): GlobeLook {
        val chosen: Instant? = if (time.isNow) null else pictures?.frames?.getOrNull(time.step)?.valid
        return GlobeLook(
            layer, chosen, time.isPlaying, isClose = motion.rested.zoom >= DetailedPicture.CLOSE, instead = if (time.isNow) instead else null,
        )
    }

    /**
     * Turns the globe a little when something covers the place.
     *
     * @param window where the globe is going to be. It may still be on its way there.
     */
    fun keepAbove(point: GeoPoint, y: Double, window: GlobeWindow? = motion.window) {
        val view = motion.viewIn(window ?: return)
        val position = view.positionOf(point)
        // Not closer to the edge of the globe: there a place is hard to see, and there may be no globe at this height.
        val target = max(y, view.centerY - view.radius * HIGHEST)
        if (position.height <= 0 || position.y <= target) return
        motion.moveTo(view.pinched(position.x, position.y, position.x, target, scale = 1.0, twist = 0.0))
    }

    private fun GlobeCamera.isAwayFrom(home: GlobeCamera) =
        zoom > 1.05 || abs(heading) > 1 || hypot(latitude - home.latitude, wrapped(longitude - home.longitude)) > 3

    private companion object {
        const val HIGHEST = 0.85
    }
}

@Composable
internal fun rememberGlobePage(home: GlobeCamera): GlobePage {
    val scope = rememberCoroutineScope()
    // The globe is large and heavy. A list may be quicker.
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val quickSpring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val saver = remember(scope) {
        listSaver<GlobePage, Any>(
            save = { page ->
                val camera = page.motion.rested
                val view = listOf(camera.latitude, camera.longitude, camera.heading, camera.zoom)
                view + listOf(page.isAway, page.layer.ordinal, page.time.isNow, page.time.seconds)
            },
            restore = { saved ->
                val camera = GlobeCamera(saved[0] as Double, saved[1] as Double, saved[2] as Double, saved[3] as Double)
                GlobePage(
                    GlobeMotion(if (saved[4] as Boolean) camera else home, scope, spring),
                    GlobeTime(scope, quickSpring, chosen = (saved[7] as Double).takeIf { saved[6] == false }),
                    GlobeLayer.entries[saved[5] as Int], home,
                )
            },
        )
    }
    val page = rememberSaveable(saver = saver) {
        GlobePage(GlobeMotion(home, scope, spring), GlobeTime(scope, quickSpring), GlobeLayer.Temperature, home)
    }
    LaunchedEffect(page, home) { page.moveHome(home) }
    return page
}

/** Tells the model what the user looks at. */
@Composable
internal fun TellLook(page: GlobePage, onLook: (GlobeLook) -> Unit) {
    LaunchedEffect(page, onLook) {
        snapshotFlow { page.look() to page.time.isDragged }.distinctUntilChanged().collectLatest { (look, isDragged) ->
            // While a finger moves the slider, nobody knows yet which picture will be needed. It is the one where the finger rests. But what is
            // on the phone already can be seen at once.
            if (isDragged) {
                onLook(look.copy(isMoving = true))
                delay(REST_MILLIS)
            }
            onLook(look)
        }
    }
}

private const val REST_MILLIS = 300L
