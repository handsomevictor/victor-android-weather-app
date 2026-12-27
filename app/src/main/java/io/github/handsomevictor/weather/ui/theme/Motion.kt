package io.github.handsomevictor.weather.ui.theme

import android.animation.ValueAnimator
import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * True when the user turned on "Remove animations". Compose ends its own animations then.
 * Everything we drive by hand (shimmer, globe, playback) has to check this.
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * How long animations take, from the settings of Android. 0 means no animations.
 *
 * Compose listens to this setting too, but Android tells an app in the background about a changed setting 10 seconds late.
 * After a visit to the settings the app would go on to move for so long. So Compose gets its scale from here, see [install].
 */
internal object SystemMotion : MotionDurationScale {
    override var scaleFactor by mutableFloatStateOf(1f)
        private set

    /** For a change while the app is visible. Android only keeps a weak reference to it. */
    private val listener = ValueAnimator.DurationScaleChangeListener { scaleFactor = it }

    /** Before the first window is made. */
    @OptIn(InternalComposeUiApi::class) // There is no other way that also leaves the clock of the tests in place.
    fun install(app: Application) {
        read(app)
        ValueAnimator.registerDurationScaleChangeListener(listener)
        WindowRecomposerPolicy.setFactory { window -> window.createLifecycleAwareWindowRecomposer(this) }
    }

    fun read(context: Context) {
        scaleFactor = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }
}

@Composable
internal fun reduceMotion(): Boolean {
    val context = LocalContext.current
    // For the first frame of the page, and for the first one after the app comes back.
    val motion = remember(context) { SystemMotion.apply { read(context) } }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { motion.read(context) }
    return motion.scaleFactor == 0f
}
