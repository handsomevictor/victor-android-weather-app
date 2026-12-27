package io.github.handsomevictor.weather.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.ui.navigation.NavigationState
import io.github.handsomevictor.weather.ui.navigation.Tab

private const val PLACE = "place"

/**
 * Opens the weather of the place that a widget shows, also when the app is open somewhere else.
 *
 * It looks like the icon of the app. So a tap on the icon later finds the app that a widget has opened.
 *
 * @param place the key of the place.
 */
fun Context.widgetIntent(place: Long): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    .setClass(this, MainActivity::class.java)
    .putExtra(PLACE, place)
    // The app that is already open gets this, instead of only coming back as the user has left it.
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** The place of the widget that was tapped. Null when the app was opened in another way, also from the list of recent apps. */
fun Intent.widgetPlace(): Long? =
    if (hasExtra(PLACE) && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) getLongExtra(PLACE, HERE) else null

/**
 * Shows the weather page when a widget was tapped, in the first frame.
 *
 * @param onOpened after that, the next tap counts again.
 */
@Composable
fun OpenTappedWidget(isTapped: Boolean, navigation: NavigationState, onOpened: () -> Unit) {
    remember(isTapped) { isTapped.also { if (it) navigation.openFirstPage(Tab.Weather) } }
    LaunchedEffect(isTapped) { if (isTapped) onOpened() }
}
