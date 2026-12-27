package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import io.github.handsomevictor.weather.ui.navigation.NavigationState
import io.github.handsomevictor.weather.ui.navigation.Tab

/** Shows an alert on top of the first page. Back leads there, wherever the user was before. */
private fun NavigationState.openAlert(id: String) {
    select(Tab.Weather)
    // The second time goes back to the first page of the tab.
    select(Tab.Weather)
    open(AlertRoute(id))
}

/**
 * The user has tapped on a notification.
 *
 * It happens while the page is composed and not in an effect after it. So the first frame of an app that was not running shows
 * the alert, not the home page for a moment. Call it before anything reads [navigation].
 *
 * @param id null when nothing was tapped.
 * @param onOpened after that, a tap on the same notification counts again.
 */
@Composable
fun OpenTappedAlert(id: String?, navigation: NavigationState, onOpened: () -> Unit) {
    remember(id) { id?.also { navigation.openAlert(it) } }
    LaunchedEffect(id) { if (id != null) onOpened() }
}
