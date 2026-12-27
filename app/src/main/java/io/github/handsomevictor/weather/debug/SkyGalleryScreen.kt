package io.github.handsomevictor.weather.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.ui.components.label
import io.github.handsomevictor.weather.ui.weather.PlacePage
import io.github.handsomevictor.weather.ui.weather.WeatherContent
import io.github.handsomevictor.weather.ui.weather.WeatherViewModel
import io.github.handsomevictor.weather.ui.weather.WithSky
import java.time.Instant

private enum class Light(val label: Int, val daylight: Float, val twilight: Float) {
    Day(R.string.sky_debug_day, 1f, 0f),
    Twilight(R.string.sky_debug_twilight, 0.6f, 1f),
    Night(R.string.sky_debug_night, 0f, 0f),
}

/** The page of the first place with every sky, by day, at sunset and in the night. */
@Composable
fun SkyGalleryScreen(model: WeatherViewModel = hiltViewModel()) {
    val pages by model.pages.collectAsStateWithLifecycle()
    val page = pages?.first() ?: return
    val state by model.state(page).collectAsStateWithLifecycle()
    var condition by rememberSaveable { mutableStateOf(WeatherCondition.Rain) }
    var light by rememberSaveable { mutableStateOf(Light.Day) }
    val sky = remember(condition, light) {
        Sky.of(condition, Instant.EPOCH, null as DayForecast?, isDay = true, windSpeed = 20.0, windDirection = 250)
            .copy(daylight = light.daylight, twilight = light.twilight)
    }
    Box(Modifier.fillMaxSize()) {
        WithSky(true) {
            state?.let { real ->
                val content = real.content
                val changed = if (content is WeatherContent.Loaded) {
                    WeatherContent.Loaded(content.page.copy(sky = sky, summary = stringResource(condition.label)))
                } else {
                    content
                }
                PlacePage(real.copy(content = changed), onRefresh = {}, drawChart = false)
            }
        }
        FlowRow(Modifier.align(Alignment.BottomStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Light.entries.forEach { ElevatedFilterChip(light == it, { light = it }, { Text(stringResource(it.label)) }) }
            WeatherCondition.entries.forEach { ElevatedFilterChip(condition == it, { condition = it }, { Text(stringResource(it.label)) }) }
        }
    }
}
