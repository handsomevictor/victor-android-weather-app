package io.github.handsomevictor.weather.ui.weather

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.ui.alerts.PlaceAlerts
import io.github.handsomevictor.weather.ui.climate.ClimateLink
import io.github.handsomevictor.weather.ui.climate.lastYearMetric
import io.github.handsomevictor.weather.ui.trend.LongTrendOf

// Cards on the page of a place that come from other parts of the app. They load their own data for the place.
// A card without anything to say does not put anything on the page, then there is no gap either.

/**
 * The warnings for the place, directly below its name and temperature. Also there when the weather could not be loaded.
 * They bring the gap below them, so that it opens and closes together with them.
 */
@Composable
fun AlertsOf(place: Place, modifier: Modifier = Modifier) = PlaceAlerts(place, modifier)

/** How the third to the sixth week will differ from the usual weather, directly below the forecast of 16 days. */
@Composable
fun TrendOf(place: Place, modifier: Modifier = Modifier) = LongTrendOf(place, modifier)

/** What the weather is usually like there, below the forecasts. @param onOpen shows the climate page. */
@Composable
fun ClimateOf(place: Place, onOpen: () -> Unit, modifier: Modifier = Modifier) = ClimateLink(place, onOpen, modifier)

/** The last line of the table with the wind and the humidity: the same day last year. */
@Composable
fun lastYearOf(place: Place): Metric = lastYearMetric(place)
