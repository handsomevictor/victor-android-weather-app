package io.github.handsomevictor.weather.ui.navigation

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityManager.LOCK_TASK_MODE_NONE
import android.app.ActivityManager.TaskDescription
import android.os.Build
import android.os.OutcomeReceiver
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.handsomevictor.weather.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.system.measureTimeMillis

/**
 * Going back from the first page leaves the app. Android would make the window smaller and smaller. Here the whole app slides out to the
 * side with the finger, and the home screen is below it.
 *
 * For that, the window is transparent as long as something moves, and only then. When the app is out, it goes behind everything else,
 * so it is there at once when the user comes back. When any of this does not work, Android does what it always does on the first page.
 *
 * @param enabled this is the first page.
 */
@Composable
internal fun SlideOutOfApp(enabled: Boolean, behind: Behind? = rememberHomeScreen(), app: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val home = remember { Uncovering(scope) }
    val slide = remember { Slide(scope, untilReady = home::await) }
    val buttons = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var width by remember { mutableIntStateOf(0) }
    var isOut by remember { mutableStateOf(false) }
    fun uncover(): Boolean {
        val wasShown = behind?.isShown
        if (behind?.show() != true) return false
        if (wasShown == false) home.begin(behind)
        return true
    }

    fun isBack() {
        isOut = false
        slide.reset()
        behind?.hide()
    }

    // Before the pages, so that they can go back in themselves first. Off when the app is out: then it can be the turn of Android.
    BackSwipe(
        enabled = enabled && behind != null && !isOut,
        width = { width },
        onStart = { slide.takeIf { uncover() } },
        onCancel = { slide.comeBack { behind?.hide() } },
        onBack = { side -> if (uncover()) slide.leave(side) { isOut = true } else isOut = true },
    )
    LaunchedEffect(isOut) {
        if (!isOut) return@LaunchedEffect
        if (behind?.isShown != true || !behind.leave()) buttons?.onBackPressed()
        // Usually the app is stopped long before this. If Android did not close it, it must not stay invisible. A busy phone can need more than 1 s.
        delay(STILL_HERE_MILLIS)
        isBack()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { isBack() }
    // The user can come back before the app has stopped.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (isOut) isBack() }

    Box(Modifier.onSizeChanged { width = it.width }) {
        val isMoving = behind?.isShown == true
        // The home screen is a little darker at first.
        if (isMoving) Box(Modifier.fillMaxSize().graphicsLayer { alpha = DIMMED * (1 - abs(slide.value)) }.background(MaterialTheme.colorScheme.scrim))
        Box(Modifier.graphicsLayer { translationX = if (home.isStuck) 0f else size.width * slide.value }.edge(slide, AppTheme.colors.divider)) { app() }
        // Nobody can tap on something that is leaving.
        if (isMoving) Box(Modifier.fillMaxSize().pointerInput(Unit) {})
    }
}

/**
 * The home screen has to draw itself again before it can be seen below the window. Until then there is only black. So the app waits before it
 * moves: something in the colour of the app instead of the black would be a bright flash.
 *
 * When the home screen is there, Android needs a moment to show it. So the app also waits for a short time in which all frames are on time. When
 * the home screen takes too long, only the wallpaper is shown, which nobody has to draw.
 */
@Stable
private class Uncovering(private val scope: CoroutineScope) {
    private var wait: Job? = null

    /** Not even the wallpaper is there. Then the app stays where it is until it leaves, and Android shows the home screen when it is drawn. */
    var isStuck by mutableStateOf(false)
        private set

    fun begin(behind: Behind) {
        wait?.cancel()
        isStuck = false
        wait = scope.launch {
            if (awaitQuiet(behind, LONGEST_UNCOVERING_MILLIS) || !behind.showOnlyWallpaper()) return@launch
            isStuck = !awaitQuiet(behind, LONGEST_WALLPAPER_MILLIS) && !behind.isThere()
        }
    }

    /** @return false when it takes too long. */
    private suspend fun awaitQuiet(behind: Behind, longest: Long): Boolean {
        val start = withFrameMillis { it }
        var last = start
        var quietSince = start.takeIf { behind.isThere() }
        while (quietSince == null || last - quietSince < QUIET_MILLIS) {
            val frame = withFrameMillis { it }
            if (frame - start > if (quietSince == null) longest else longest + QUIET_MILLIS) return false
            quietSince = when {
                !behind.isThere() -> null
                frame - last > LATE_FRAME_MILLIS -> frame
                else -> quietSince ?: frame
            }
            last = frame
        }
        return true
    }

    suspend fun await() = wait?.join() ?: Unit
}

/** The longest time that Android needed on a quiet emulator was 60 ms, usually it is less than 10. The app moves one or two frames after this. */
private const val QUIET_MILLIS = 50L

/** After this, only the wallpaper is shown. It should be rare: then the home screen makes the app smaller when it leaves. */
private const val LONGEST_UNCOVERING_MILLIS = 500L

/**
 * Usually it takes a few frames. But when the home screen was closed completely, Android starts it again in the background, and shows nothing new
 * for 5 s after that. Whoever leaves the app just then waits for it, because the only other way out makes the app smaller.
 */
private const val LONGEST_WALLPAPER_MILLIS = 5_000L

/** Two frames of a screen with 60 Hz. */
private const val LATE_FRAME_MILLIS = 34L
private const val STILL_HERE_MILLIS = 3_000L

/** What is below the window of the app. */
@Stable
internal interface Behind {
    val isShown: Boolean

    /** @return false when it cannot be shown. */
    fun show(): Boolean

    /** To be asked once for each frame. @return false when Android is not done with it yet. */
    fun isThere(): Boolean

    /** For a phone that is too busy. The rest comes when the app has left. @return false when that does not make it faster. */
    fun showOnlyWallpaper(): Boolean
    fun hide()

    /** Everything else comes to the front. @return false when that is not possible. */
    fun leave(): Boolean
}

@Composable
private fun rememberHomeScreen(): Behind? {
    val activity = LocalActivity.current ?: return null
    // When the app has left, the overview of the open apps shows this colour instead of a picture. The next start begins with it, too.
    val background = AppTheme.colors.background.toArgb()
    LaunchedEffect(activity, background) { activity.setTaskDescription(TaskDescription.Builder().setBackgroundColor(background).build()) }
    return remember(activity) { HomeScreen(activity) }
}

/**
 * The home screen, or the app that was open before.
 *
 * A window can ask for the wallpaper, and that is always there. On Android 13 it comes at once, before the icons. Since Android 14 it waits for
 * everything else that gets visible with it, so there it only helps without the home screen. A window that asks for it counts as one that covers
 * all others. So the home screen only comes when the app has left, and it shows its own animation: the app gets smaller and goes into its icon.
 *
 * Android 16 fades the home screen in, and shows the wallpaper only when that is over. Until then the icons are in front of black.
 */
internal class HomeScreen(
    private val activity: Activity,
    /**
     * When the home screen was closed to save memory, Android 17 starts it again in the background. After that it takes it for visible although it
     * is not, and shows only black.
     */
    private val canBeLost: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN,
) : Behind {
    private val window get() = activity.window
    private val saysWhenDrawn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
    override var isShown by mutableStateOf(false)
        private set

    /** Always true on Android 13, which does not say it. Another thread sets it. */
    private var isDrawn = AtomicBoolean(true)

    @Volatile
    private var isFadingIn = false

    private var isHiding = false

    override fun show(): Boolean {
        isHiding = false
        if (!isShown && canShow()) setTransparent(true)
        return isShown
    }

    override fun isThere(): Boolean {
        if (saysWhenDrawn) return isDrawn.get()
        // Android looks for the wallpaper only when a window changes the next time. This counts as a change.
        window.attributes = window.attributes
        // Nothing says when the icons are there. But until then Android is busy, and slow to answer. What it answers does not matter.
        return measureTimeMillis { activity.windowManager.currentWindowMetrics.windowInsets } <= AT_ONCE_MILLIS
    }

    override fun showOnlyWallpaper(): Boolean {
        if (!isShown || isDrawn.get()) return false
        if (isFadingIn) return true
        window.addFlags(FLAG_SHOW_WALLPAPER)
        // When Android knows that, it looks again at what is behind this window, and does not wait for the home screen any more.
        window.decorView.postOnAnimation { window.decorView.post { if (isShown) setTranslucent(true) } }
        return true
    }

    override fun hide() {
        if (!isShown) return
        isHiding = true
        // The app has to be in front of the home screen again before that goes away. Otherwise there is only black for a moment.
        val view = window.decorView
        view.postOnAnimation {
            view.postOnAnimation {
                if (isHiding) setTransparent(false)
                isHiding = false
            }
        }
    }

    // Not finish(), and not the way of Android: it finishes an app that was opened by anything but the icon, and the next start is slow.
    override fun leave() = activity.moveTaskToBack(true)

    /** Beside another app there is no home screen behind this one, and a pinned app cannot be left. */
    private fun canShow() = activity.isTaskRoot && !activity.isInMultiWindowMode &&
        activity.getSystemService<ActivityManager>()?.lockTaskModeState == LOCK_TASK_MODE_NONE

    private fun setTransparent(isTransparent: Boolean) {
        isShown = setTranslucent(isTransparent) && isTransparent
        // Nothing says whether it is lost. But then it helps to cover it once.
        if (isShown && canBeLost && setTranslucent(false)) isShown = setTranslucent(true)
        window.decorView.background?.alpha = if (isShown) 0 else 255
        window.setFlags(if (isShown && !saysWhenDrawn) FLAG_SHOW_WALLPAPER else 0, FLAG_SHOW_WALLPAPER)
        // Android shows its last picture of the app until the app has drawn itself again. One of a transparent window is black.
        activity.setRecentsScreenshotEnabled(!isShown)
        if (isShown && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) askWhenDrawn()
    }

    /**
     * Nothing tells an app that something behind it is drawn. But Android changes the windows one after the other. So this asks for a change that
     * is not possible. Android refuses it as soon as the change before is done: when everything that gets visible now is drawn.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun askWhenDrawn() {
        val isDrawn = AtomicBoolean().also { isDrawn = it }
        val fadeIn = if (Build.VERSION.SDK_INT == Build.VERSION_CODES.BAKLAVA) FADE_IN_MILLIS * transitionScale() else 0f
        val start = SystemClock.uptimeMillis()
        isFadingIn = false
        fun answered() {
            isFadingIn = fadeIn > 0
            // When Android needed long until here, it also begins late to fade in: up to 0.6 s, on a very busy emulator.
            val late = (2 * (SystemClock.uptimeMillis() - start - 100)).coerceIn(0, 600)
            if (isFadingIn) window.decorView.postDelayed({ isDrawn.set(true) }, fadeIn.toLong() + late) else isDrawn.set(true)
        }
        val answer = object : OutcomeReceiver<Void?, Throwable> {
            override fun onResult(result: Void?) = answered()
            override fun onError(error: Throwable) = answered()
        }
        try {
            activity.requestFullscreenMode(Activity.FULLSCREEN_MODE_REQUEST_EXIT, answer)
        } catch (e: RuntimeException) {
            Log.w("SlideOutOfApp", "The window cannot ask", e)
            isDrawn.set(true)
        }
    }

    /** A setting of the phone. "Remove animations" makes it 0. */
    private fun transitionScale() = Settings.Global.getFloat(activity.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f)

    /** @return whether anything has changed. */
    private fun setTranslucent(isTranslucent: Boolean) = try {
        activity.setTranslucent(isTranslucent)
    } catch (e: RuntimeException) {
        // It asks the system. The app works without it.
        Log.w("SlideOutOfApp", "The window cannot change", e)
        false
    }
}

/** Usually it takes less than 1 ms. */
private const val AT_ONCE_MILLIS = 3L

/** On an emulator it took 237 to 267 ms. The app moves about 60 ms after this. */
private const val FADE_IN_MILLIS = 250f
