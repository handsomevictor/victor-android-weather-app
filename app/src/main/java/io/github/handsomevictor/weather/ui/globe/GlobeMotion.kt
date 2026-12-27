package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Velocity
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeFling
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.domain.globe.wrapped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow

/** The part of the page in which the whole globe can be seen, in pixels. */
internal data class GlobeWindow(val centerX: Double, val centerY: Double, val radius: Double)

/**
 * How the globe is turned, and how it moves. Only drawing reads [camera]: a turning globe draws new frames, but nothing is composed
 * or laid out again.
 *
 * Every movement starts from where the globe is now and ends at once when a finger comes down.
 *
 * @param spring for movements that no finger makes. With removed animations the globe is there in one step.
 */
@Stable
internal class GlobeMotion(
    initial: GlobeCamera,
    private val scope: CoroutineScope,
    private val spring: AnimationSpec<Float>,
    private val now: () -> Long = System::nanoTime,
) {
    var camera by mutableStateOf(initial)
        private set

    /** Null until the page is laid out for the first time. */
    var window by mutableStateOf<GlobeWindow?>(null)

    var isMoving by mutableStateOf(false)
        private set

    /** Where the globe has stopped the last time. For everything that must not run in every frame. */
    var rested by mutableStateOf(initial)
        private set

    private var movement: Job? = null

    /** The zoom that the fingers ask for. Outside of the limits the globe follows them less and less. */
    private var wantedZoom = initial.zoom

    val view: GlobeView? get() = window?.let(::viewIn)

    fun viewIn(window: GlobeWindow) = GlobeView(camera, window.centerX, window.centerY, window.radius)

    /** From then on, nobody sees any more that a movement goes on. */
    private var seenUntil = Long.MAX_VALUE

    /** Returns whether it was moving, so that the finger only wanted to stop it. */
    fun stop(): Boolean {
        val wasMoving = movement?.isActive == true && now() < seenUntil
        movement?.cancel()
        movement = null
        wantedZoom = camera.zoom
        return wasMoving
    }

    /** One finger, see [GlobeView.dragged]. */
    fun drag(from: Offset, to: Offset) {
        val view = view ?: return
        isMoving = true
        camera = view.dragged(from.x.toDouble(), from.y.toDouble(), to.x.toDouble(), to.y.toDouble())
    }

    /** Two fingers. The place between them moves with them. */
    fun pinch(from: Offset, to: Offset, scale: Float, twist: Float) {
        val view = view ?: return
        isMoving = true
        wantedZoom *= scale
        val inside = wantedZoom.coerceIn(ZOOM)
        val zoom = inside * (wantedZoom / inside).pow(RESISTANCE)
        camera = view.pinched(
            from.x.toDouble(), from.y.toDouble(), to.x.toDouble(), to.y.toDouble(), zoom / camera.zoom, twist.toDouble(),
        )
    }

    /**
     * The fingers have left. A quick movement goes on and gets slower. What the globe cannot keep goes back: a zoom outside of the
     * limits, and a small tilt that nobody wanted.
     */
    fun release(at: Offset, velocity: Velocity) {
        val view = view ?: return settle()
        val target = camera.copy(
            zoom = camera.zoom.coerceIn(ZOOM), heading = if (abs(camera.heading) < STRAIGHT) 0.0 else camera.heading,
        )
        when {
            target != camera -> run {
                val scale = target.zoom / camera.zoom
                val twist = target.heading - camera.heading
                animate(0f, 1f, animationSpec = spring) { part, _ -> camera = view.around(at, scale.pow(part.toDouble()), twist * part) }
                // The spring ends close to its target, not exactly on it.
                camera = camera.copy(zoom = target.zoom, heading = target.heading)
            }
            velocity == Velocity.Zero -> settle()
            else -> fling(GlobeFling.from(view, at.x.toDouble(), at.y.toDouble(), velocity.x.toDouble(), velocity.y.toDouble()))
        }
    }

    /** Twice as large. The place under the finger stays there. At the largest zoom it goes back to the whole globe. */
    fun zoomIn(at: Offset) {
        if (camera.zoom >= ZOOM.endInclusive * 0.99) return moveTo(camera.copy(zoom = 1.0))
        zoomBy(2.0, at)
    }

    fun zoomBy(factor: Double, at: Offset? = null) {
        val view = view ?: return
        val from = at ?: Offset(view.centerX.toFloat(), view.centerY.toFloat())
        val scale = (camera.zoom * factor).coerceIn(ZOOM) / camera.zoom
        run { animate(0f, 1f, animationSpec = spring) { part, _ -> camera = view.around(from, scale.pow(part.toDouble()), 0.0) } }
    }

    fun moveTo(target: GlobeCamera) {
        val start = camera
        run {
            animate(0f, 1f, animationSpec = spring) { part, _ -> camera = start.towards(target, part.toDouble()) }
            camera = target
        }
    }

    /** Without a movement on the way, for example when the place of the user becomes known. */
    fun jumpTo(target: GlobeCamera) {
        stop()
        camera = target
        settle()
    }

    /** By a part of what can be seen, for people who cannot drag. */
    fun look(east: Int, north: Int) {
        val step = STEP / camera.zoom
        val latitude = (camera.latitude + north * step).coerceIn(-90.0, 90.0)
        moveTo(camera.copy(latitude = latitude, longitude = wrapped(camera.longitude + east * step)))
    }

    fun placeAt(position: Offset): GeoPoint? = view?.placeAt(position.x.toDouble(), position.y.toDouble())

    private fun GlobeView.around(at: Offset, scale: Double, twist: Double) =
        pinched(at.x.toDouble(), at.y.toDouble(), at.x.toDouble(), at.y.toDouble(), scale, twist)

    private fun fling(fling: GlobeFling) {
        val released = now()
        run {
            val view = view ?: return@run
            // The end is so slow that it looks still, long before it is.
            seenUntil = released + (fling.secondsUntilStill(Math.toDegrees(LAST_BIT / view.camera.zoom)) * 1e9).toLong()
            // Half a pixel is the smallest movement that can be seen.
            val end = fling.secondsUntilStill(Math.toDegrees(0.5 / view.radius))
            var start: Long? = null
            var seconds: Double
            do {
                seconds = withFrameNanos { frame ->
                    // It goes on in the first frame after the finger has left, see SmoothFling.
                    val from = start ?: (frame - (now() - released).coerceIn(0, LONGEST_START)).also { start = it }
                    ((frame - from) / 1e9).also { camera = fling.at(it) }
                }
            } while (seconds < end)
        }
    }

    private fun run(move: suspend () -> Unit) {
        movement?.cancel()
        isMoving = true
        seenUntil = Long.MAX_VALUE
        movement = scope.launch {
            move()
            settle()
        }
    }

    private fun settle() {
        wantedZoom = camera.zoom
        rested = camera
        isMoving = false
    }

    companion object {
        val ZOOM = 1.0..8.0
        private const val RESISTANCE = 0.3

        /** Two fingers never move exactly straight. A smaller turn than this, in degrees, was not wanted. */
        private const val STRAIGHT = 12.0

        /** In degrees, when the whole globe can be seen. */
        private const val STEP = 30.0

        /** About 3 dp, as a part of the radius of the whole globe. When only that is left to go, it looks still. */
        private const val LAST_BIT = 0.02
        private const val LONGEST_START = 20_000_000L
    }
}
