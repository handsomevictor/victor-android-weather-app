package io.github.handsomevictor.weather

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.handsomevictor.weather.core.catchUpWithLanguage
import io.github.handsomevictor.weather.core.holdFirstPicture
import io.github.handsomevictor.weather.core.reconnections
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.notify.alertId
import io.github.handsomevictor.weather.ui.AppContent
import io.github.handsomevictor.weather.ui.LocalStartPicture
import io.github.handsomevictor.weather.ui.StartPicture
import io.github.handsomevictor.weather.ui.navigation.BackEdge
import io.github.handsomevictor.weather.ui.navigation.LocalBackEdge
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import io.github.handsomevictor.weather.ui.theme.WithFontSize
import io.github.handsomevictor.weather.widget.Widgets
import io.github.handsomevictor.weather.widget.widgetPlace
import io.github.handsomevictor.weather.work.AlertPolling
import io.github.handsomevictor.weather.work.RefreshTrigger
import io.github.handsomevictor.weather.work.UpdateSchedule
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var refresher: WidgetRefresher

    @Inject lateinit var widgets: Widgets

    @Inject lateinit var open: OpenPlace

    @Inject lateinit var settings: Settings

    @Inject lateinit var updateSchedule: UpdateSchedule

    @Inject lateinit var alerts: AlertPolling

    @Inject @AppScope
    lateinit var scope: CoroutineScope

    /** The alert whose notification was tapped, until its page is open. */
    private var tappedAlert by mutableStateOf<String?>(null)

    /** A widget was tapped, and the weather page is not open yet. */
    private var isWidgetTapped by mutableStateOf(false)

    /** Only for Android 13. Later versions say themselves from where a finger goes back. */
    private val backEdge = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) BackEdge() else null

    /** The language of the texts in the window. */
    private var shownLanguage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // AppTheme sets the colour of the system bar icons, because the app has its own theme setting.
        WindowCompat.enableEdgeToEdge(window)
        // The bottom bar paints its own background behind the system buttons.
        window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        if (isSecondOne()) return finish()
        catchUpWithLanguage(shown = { shownLanguage })
        // A restored activity still has its old intent, and its pages are restored too.
        if (savedInstanceState == null) follow(intent)
        // Nothing on the screen may change its unit or its size after the start. WeatherApp has begun to read this, so there is almost
        // nothing to wait for.
        val (savedUnits, savedFontSize) = runBlocking { settings.units.first() to settings.fontSize.first() }
        val startPicture = StartPicture()
        holdFirstPicture(LONGEST_START_PICTURE_MILLIS) { !startPicture.isWaited }
        setContent {
            val units by settings.units.collectAsStateWithLifecycle(savedUnits)
            val fontSize by settings.fontSize.collectAsStateWithLifecycle(savedFontSize)
            val language = stringResource(R.string.widget_language)
            SideEffect { shownLanguage = language }
            AppTheme {
                CompositionLocalProvider(LocalUnits provides units, LocalStartPicture provides startPicture, LocalBackEdge provides backEdge) {
                    WithFontSize(fontSize) { AppContent(tappedAlert, onAlertOpened = { tappedAlert = null }, isWidgetTapped, onWidgetOpened = { isWidgetTapped = false }) }
                }
            }
        }
        scope.launch { updateSchedule.start() }
        alerts.start()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { reconnections().collect { refresh(RefreshTrigger.Reconnected) } }
        }
    }

    /**
     * The icon was tapped, and the app is already there with a page of Android on top. When a notification had opened the app, Android then
     * starts it again above that page. Without this one, the user sees what was there before.
     */
    private fun isSecondOne() = !isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** Opens what the user has tapped outside of the app. */
    private fun follow(intent: Intent) {
        intent.alertId()?.let { tappedAlert = it }
        intent.widgetPlace()?.let {
            open.open(it)
            isWidgetTapped = true
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        backEdge?.onTouch(event, window.decorView.width)
        return super.dispatchTouchEvent(event)
    }

    override fun onStart() {
        super.onStart()
        refresh(RefreshTrigger.AppOpened)
        scope.launch { widgets.updatePreviews() }
    }

    /** Goes on when the app is closed again at once. */
    private fun refresh(trigger: RefreshTrigger) {
        scope.launch { refresher.refreshAll(trigger, open.wanted.value ?: open.shown.value) }
        scope.launch { alerts.check(CheckReason.AppOpened) }
    }

    private companion object {
        /** The database needs some hundredths of a second. When something is wrong with it, the other tabs still work. */
        const val LONGEST_START_PICTURE_MILLIS = 3_000L
    }
}
