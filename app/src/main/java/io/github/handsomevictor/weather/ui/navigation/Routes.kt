package io.github.handsomevictor.weather.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.settings.Licence
import kotlinx.serialization.Serializable

@Serializable
data object WeatherRoute : NavKey

@Serializable
data object ClimateRoute : NavKey

@Serializable
data object GlobeRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data object PlacesRoute : NavKey

/** @param replaces the grid point of the place on the climate page that is replaced. Null when a place is added. */
@Serializable
data class ClimatePlacesRoute(val replaces: String? = null) : NavKey

@Serializable
data object WidgetSettingsRoute : NavKey

@Serializable
data object AboutRoute : NavKey

@Serializable
data object LibrariesRoute : NavKey

@Serializable
data class LicenceRoute(val licence: Licence) : NavKey

@Serializable
data object AlertSettingsRoute : NavKey

@Serializable
data object AlertHistoryRoute : NavKey

@Serializable
data object AlertDiagnosticsRoute : NavKey

/** @param id see AlertKey.id */
@Serializable
data class AlertRoute(val id: String) : NavKey

@Serializable
data object MeteoFranceKeyRoute : NavKey

/** Only reachable in debug builds. */
@Serializable
data object AlertDebugRoute : NavKey

@Serializable
data object UpdateRoute : NavKey

/** Only reachable in debug builds. */
@Serializable
data object DebugRoute : NavKey

/** Only reachable in debug builds. */
@Serializable
data object WidgetGalleryRoute : NavKey

/** Only reachable in debug builds. */
@Serializable
data object SkyGalleryRoute : NavKey

/** The four tabs, in the order of the bottom bar. */
enum class Tab(val route: NavKey, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    Weather(WeatherRoute, R.drawable.ic_tab_weather, R.string.tab_weather),
    Climate(ClimateRoute, R.drawable.ic_tab_climate, R.string.tab_climate),
    Globe(GlobeRoute, R.drawable.ic_tab_globe, R.string.tab_globe),
    Settings(SettingsRoute, R.drawable.ic_tab_settings, R.string.tab_settings),
}
