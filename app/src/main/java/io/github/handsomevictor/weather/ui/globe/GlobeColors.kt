package io.github.handsomevictor.weather.ui.globe

import android.content.res.Resources
import androidx.annotation.ArrayRes
import androidx.annotation.ColorRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalResources
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import io.github.handsomevictor.weather.ui.theme.AppTheme

/** The tokens of the globe. The values live in res/values/theme_tokens.xml. */
@Immutable
internal class GlobeColors(
    val isDark: Boolean,
    val sea: Color,
    val land: Color,
    val line: Color,
    /** Around the lines, so that they can be seen on every colour. */
    val halo: Color,
    /** The dot of a city of the world. */
    val city: Color,
    val temperature: List<Color>,
    val precipitation: List<Color>,
) {
    fun ramp(layer: GlobeLayer, scale: GlobeScale) = when (layer) {
        GlobeLayer.Temperature -> GlobeRamp(TEMPERATURES.map(scale::shareOf), temperature)
        GlobeLayer.Precipitation -> GlobeRamp(AMOUNTS.map(scale::shareOf), precipitation)
    }

    companion object {
        /** In Celsius. Colder and warmer places look like the first and the last one. */
        val TEMPERATURES = listOf(-60.0, -40.0, -25.0, -10.0, 0.0, 10.0, 20.0, 30.0, 40.0, 50.0)

        /** In mm in 3 hours. */
        val AMOUNTS = listOf(0.0, 0.6, 2.2, 6.0, 18.0, 50.0)
    }
}

/** Which colour a value has. The [positions] go from 0 to 1, like the pixels of the pictures. In between, the colours change evenly. */
internal class GlobeRamp(private val positions: List<Double>, private val colors: List<Color>) {
    fun colorAt(position: Double): Color {
        val after = positions.indexOfFirst { it > position }
        if (after == -1) return colors.last()
        if (after == 0) return colors.first()
        val start = positions[after - 1]
        return lerp(colors[after - 1], colors[after], ((position - start) / (positions[after] - start)).toFloat())
    }
}

@Composable
internal fun globeColors(): GlobeColors {
    val resources = LocalResources.current
    val isDark = AppTheme.colors.isDark
    return remember(resources, isDark) { resources.globeColors(isDark) }
}

internal fun Resources.globeColors(isDark: Boolean): GlobeColors = if (isDark) {
    GlobeColors(
        isDark = true,
        sea = color(R.color.dark_globe_sea),
        land = color(R.color.dark_globe_land),
        line = color(R.color.dark_globe_line),
        halo = color(R.color.dark_globe_halo),
        city = color(R.color.dark_globe_city),
        temperature = colors(R.array.dark_globe_temperature),
        precipitation = colors(R.array.dark_globe_precipitation),
    )
} else {
    GlobeColors(
        isDark = false,
        sea = color(R.color.light_globe_sea),
        land = color(R.color.light_globe_land),
        line = color(R.color.light_globe_line),
        halo = color(R.color.light_globe_halo),
        city = color(R.color.light_globe_city),
        temperature = colors(R.array.light_globe_temperature),
        precipitation = colors(R.array.light_globe_precipitation),
    )
}

private fun Resources.color(@ColorRes id: Int) = Color(getColor(id, null))

private fun Resources.colors(@ArrayRes id: Int): List<Color> {
    val array = obtainTypedArray(id)
    return List(array.length()) { Color(array.getColor(it, 0)) }.also { array.recycle() }
}
