package io.github.handsomevictor.weather.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.debug.AlertDebugScreen
import io.github.handsomevictor.weather.debug.DebugScreen
import io.github.handsomevictor.weather.debug.SkyGalleryScreen
import io.github.handsomevictor.weather.debug.WidgetGalleryScreen
import io.github.handsomevictor.weather.ui.alerts.AlertDiagnosticsScreen
import io.github.handsomevictor.weather.ui.alerts.AlertHistoryScreen
import io.github.handsomevictor.weather.ui.alerts.AlertScreen
import io.github.handsomevictor.weather.ui.alerts.AlertSettingsScreen
import io.github.handsomevictor.weather.ui.alerts.OpenTappedAlert
import io.github.handsomevictor.weather.ui.alerts.WithPlaceAlerts
import io.github.handsomevictor.weather.ui.climate.ClimatePlacesScreen
import io.github.handsomevictor.weather.ui.climate.ClimateScreen
import io.github.handsomevictor.weather.ui.globe.GlobeScreen
import io.github.handsomevictor.weather.ui.navigation.AboutRoute
import io.github.handsomevictor.weather.ui.navigation.AlertDebugRoute
import io.github.handsomevictor.weather.ui.navigation.AlertDiagnosticsRoute
import io.github.handsomevictor.weather.ui.navigation.AlertHistoryRoute
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import io.github.handsomevictor.weather.ui.navigation.AlertSettingsRoute
import io.github.handsomevictor.weather.ui.navigation.BottomBar
import io.github.handsomevictor.weather.ui.navigation.ClimatePlacesRoute
import io.github.handsomevictor.weather.ui.navigation.ClimateRoute
import io.github.handsomevictor.weather.ui.navigation.DebugRoute
import io.github.handsomevictor.weather.ui.navigation.GlobeRoute
import io.github.handsomevictor.weather.ui.navigation.LibrariesRoute
import io.github.handsomevictor.weather.ui.navigation.LicenceRoute
import io.github.handsomevictor.weather.ui.navigation.MeteoFranceKeyRoute
import io.github.handsomevictor.weather.ui.navigation.Pages
import io.github.handsomevictor.weather.ui.navigation.PlacesRoute
import io.github.handsomevictor.weather.ui.navigation.SettingsRoute
import io.github.handsomevictor.weather.ui.navigation.SkyGalleryRoute
import io.github.handsomevictor.weather.ui.navigation.SlideOutOfApp
import io.github.handsomevictor.weather.ui.navigation.Tab
import io.github.handsomevictor.weather.ui.navigation.ToTheEdges
import io.github.handsomevictor.weather.ui.navigation.UpdateRoute
import io.github.handsomevictor.weather.ui.navigation.WeatherRoute
import io.github.handsomevictor.weather.ui.navigation.WidgetGalleryRoute
import io.github.handsomevictor.weather.ui.navigation.WidgetSettingsRoute
import io.github.handsomevictor.weather.ui.navigation.rememberNavigationState
import io.github.handsomevictor.weather.ui.places.PlacesScreen
import io.github.handsomevictor.weather.ui.settings.AboutScreen
import io.github.handsomevictor.weather.ui.settings.LibrariesScreen
import io.github.handsomevictor.weather.ui.settings.LicenceScreen
import io.github.handsomevictor.weather.ui.settings.MeteoFranceKeyScreen
import io.github.handsomevictor.weather.ui.settings.SettingsScreen
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.update.UpdateScreen
import io.github.handsomevictor.weather.ui.update.tabWithNews
import io.github.handsomevictor.weather.ui.weather.WeatherScreen
import io.github.handsomevictor.weather.ui.widgets.WidgetSettingsScreen
import io.github.handsomevictor.weather.widget.OpenTappedWidget
import kotlin.math.max

/** @param tappedAlert the id of the alert whose notification was tapped. */
@Composable
fun AppContent(tappedAlert: String?, onAlertOpened: () -> Unit, isWidgetTapped: Boolean, onWidgetOpened: () -> Unit) {
    val navigation = rememberNavigationState()
    OpenTappedWidget(isWidgetTapped, navigation, onWidgetOpened)
    OpenTappedAlert(tappedAlert, navigation, onAlertOpened)
    val entries = navigation.entries(
        entryProvider<NavKey> {
            entry<WeatherRoute>(metadata = ToTheEdges) {
                WithPlaceAlerts(onOpen = { navigation.open(AlertRoute(it)) }) {
                    WeatherScreen(onOpenPlaces = { navigation.open(PlacesRoute) }, onOpenClimate = { navigation.openFirstPage(Tab.Climate) })
                }
            }
            entry<PlacesRoute> { PlacesScreen(onBack = navigation::back) }
            entry<ClimateRoute> { ClimateScreen(onChoosePlace = { navigation.open(ClimatePlacesRoute(it?.point?.id)) }) }
            entry<ClimatePlacesRoute> { ClimatePlacesScreen(it.replaces?.let(GridPoint::parse), onBack = navigation::back) }
            entry<GlobeRoute> { GlobeScreen() }
            entry<SettingsRoute> { SettingsScreen(onOpen = navigation::open) }
            entry<WidgetSettingsRoute> { WidgetSettingsScreen(onBack = navigation::back) }
            entry<AboutRoute> { AboutScreen(onOpen = navigation::open, onBack = navigation::back) }
            entry<LibrariesRoute> { LibrariesScreen(onOpen = navigation::open, onBack = navigation::back) }
            entry<LicenceRoute> { LicenceScreen(it.licence, onBack = navigation::back) }
            entry<AlertSettingsRoute> { AlertSettingsScreen(onBack = navigation::back, onOpen = navigation::open) }
            entry<AlertDiagnosticsRoute> { AlertDiagnosticsScreen(onBack = navigation::back) }
            entry<AlertHistoryRoute> { AlertHistoryScreen(onBack = navigation::back, onOpen = navigation::open) }
            entry<AlertRoute> { AlertScreen(it.id, onBack = navigation::back) }
            entry<MeteoFranceKeyRoute> { MeteoFranceKeyScreen(onBack = navigation::back) }
            entry<AlertDebugRoute> { AlertDebugScreen(onBack = navigation::back, onOpen = { navigation.open(AlertRoute(it)) }) }
            entry<UpdateRoute> { UpdateScreen(onBack = navigation::back) }
            entry<DebugRoute> { DebugScreen() }
            entry<WidgetGalleryRoute> { WidgetGalleryScreen() }
            entry<SkyGalleryRoute> { SkyGalleryScreen() }
        },
    )
    SlideOutOfApp(enabled = entries.size == 1) {
        Column(Modifier.fillMaxSize().background(AppTheme.colors.background)) {
            Pages(
                entries,
                step = navigation::step,
                onBack = navigation::back,
                modifier = Modifier.weight(1f),
                // In landscape the system buttons or the camera can be at the side.
                pageModifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            )
            BottomBar(navigation.selectedTab, onSelect = navigation::select, Modifier.behindKeyboard(), news = tabWithNews())
        }
    }
}

/** The keyboard lies on top of the bar, which stays where it is. The page above ends where the keyboard begins. */
@Composable
private fun Modifier.behindKeyboard(): Modifier {
    val keyboard = WindowInsets.ime
    return layout { measurable, constraints ->
        val bar = measurable.measure(constraints)
        val height = max(bar.height, keyboard.getBottom(this))
        layout(bar.width, height) { bar.place(0, height - bar.height) }
    }
}
