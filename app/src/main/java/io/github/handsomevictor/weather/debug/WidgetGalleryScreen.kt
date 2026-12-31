package io.github.handsomevictor.weather.debug

import android.content.Context
import android.content.res.Configuration
import android.util.SizeF
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import io.github.handsomevictor.weather.widget.SampleWeather
import io.github.handsomevictor.weather.widget.WidgetContent
import io.github.handsomevictor.weather.widget.WidgetKind
import io.github.handsomevictor.weather.widget.WidgetState
import io.github.handsomevictor.weather.widget.WidgetViews
import io.github.handsomevictor.weather.widget.sampleContent
import io.github.handsomevictor.weather.widget.widgetPalettes

/** Every look of the widgets in both themes and with different weather, in the sizes of the design and in those of a phone with high cells. */
@Composable
fun WidgetGalleryScreen() {
    var state by rememberSaveable { mutableStateOf(WidgetState.Fresh) }
    var systemColors by rememberSaveable { mutableStateOf(false) }
    var weather by rememberSaveable { mutableStateOf(SampleWeather.Showers) }
    val content = remember(state, weather) { sampleContent(state, weather) }
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            WidgetState.entries.forEach { FilterChip(state == it, { state = it }, { Text(stringResource(it.label)) }) }
            // The names of the samples are only for the people who work on the app.
            SampleWeather.entries.forEach { FilterChip(weather == it, { weather = it }, { Text(it.name) }) }
            FilterChip(systemColors, { systemColors = !systemColors }, { Text(stringResource(R.string.gallery_system_colors)) })
        }
        for (dark in listOf(true, false)) {
            Column(
                Modifier.fillMaxWidth().background(colorResource(if (dark) R.color.dark_background else R.color.light_divider)).padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                for (size in listOf(SizeF(360f, 300f), SizeF(360f, 196f), SizeF(360f, 92f), SizeF(360f, 404f), SizeF(309f, 411f), SizeF(309f, 270f), SizeF(309f, 127f), SizeF(327f, 172f), SizeF(259f, 173f))) {
                    Widget(WidgetKind.Clock, size, content, dark, systemColors)
                }
                for ((wide, high) in listOf(172f to 196f, 151f to 270f)) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Widget(WidgetKind.Square, SizeF(wide, high), content, dark, systemColors)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val low = if (high > 200) 127f else 92f
                        Widget(WidgetKind.Square, SizeF(wide, low), content, dark, systemColors)
                        Widget(WidgetKind.Weather, SizeF(wide, low), content, dark, systemColors)
                    }
                }
            }
        }
    }
}

@Composable
private fun Widget(kind: WidgetKind, size: SizeF, content: WidgetContent, dark: Boolean, systemColors: Boolean) {
    val context = LocalContext.current.withTheme(dark, LocalConfiguration.current)
    val units = LocalUnits.current
    AndroidView(
        factory = { FrameLayout(it) },
        modifier = Modifier.size(size.width.dp, size.height.dp),
        update = { frame ->
            frame.removeAllViews()
            val views = WidgetViews(context, widgetPalettes(context, systemColors), units).build(kind, size, content)
            // The launcher does the same in its own process.
            frame.addView(views.apply(context, frame))
        },
    )
}

private fun Context.withTheme(dark: Boolean, configuration: Configuration): Context = createConfigurationContext(
    Configuration(configuration).apply {
        val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
    },
)

private val WidgetState.label: Int
    get() = when (this) {
        WidgetState.Loading -> R.string.gallery_loading
        WidgetState.Fresh -> R.string.gallery_fresh
        WidgetState.Stale -> R.string.gallery_stale
        WidgetState.Expired -> R.string.gallery_expired
    }
