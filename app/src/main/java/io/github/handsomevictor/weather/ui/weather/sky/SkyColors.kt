package io.github.handsomevictor.weather.ui.weather.sky

import android.content.res.Resources
import androidx.annotation.ArrayRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.colorResource
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme

/** The colours of a sky from the top to the bottom of the screen. */
@Immutable
internal data class Stops(val top: Color, val middle: Color, val bottom: Color) {
    fun towards(other: Stops, part: Float) = Stops(lerp(top, other.top, part), lerp(middle, other.middle, part), lerp(bottom, other.bottom, part))
    fun map(change: (Color) -> Color) = Stops(change(top), change(middle), change(bottom))
}

/** All colours of all skies, see theme_tokens.xml. */
@Immutable
internal class SkyColors(
    private val clearDay: Stops,
    private val cloudyDay: Stops,
    private val darkDay: Stops,
    private val snowDay: Stops,
    private val fogDay: Stops,
    private val twilight: Stops,
    private val clearNight: Stops,
    private val cloudyNight: Stops,
    private val unknown: Stops,
    private val brightClouds: List<Color>,
    private val darkClouds: List<Color>,
    private val sunlight: Color,
    private val sunset: Color,
    val rain: Color,
    val snow: Color,
    val star: Color,
    val lightning: Color,
    val shade: Color,
    /** Somebody who has chosen the dark theme does not want a bright sky in the evening. */
    private val darkTheme: Color?,
) {
    fun of(sky: Sky): Stops {
        val covered = smooth(0.35f, 0.95f, sky.clouds)
        val day = clearDay.towards(cloudyDay, covered).towards(darkDay, sky.gloom).towards(snowDay, (sky.snow * 2).coerceAtMost(0.8f)).towards(fogDay, sky.fog)
        val evening = day.towards(twilight, sky.twilight * (1 - 0.75f * covered))
        val night = clearNight.towards(cloudyNight, covered)
        val light = maxOf(sky.daylight, 0.85f * sky.twilight * (1 - covered))
        val stops = night.towards(evening, light).towards(unknown, sky.unknown)
        // The night is dark already.
        return if (darkTheme == null) stops else stops.map { lerp(it, darkTheme, DIMMED * light) }
    }

    /** How much of the dark colour [shade] has to lie on the [brightest] part of the sky, so that it has no more than this [luminance]. */
    fun shadeFor(brightest: Color, luminance: Float): Float =
        (0..40).map { it / 50f }.first { it == 0.8f || lerp(brightest, shade, it).luminance() <= luminance }

    /** How strong a [light] in front of [behind] can be, so that texts are readable on it. */
    fun readable(light: Color, behind: Color): Float =
        (100 downTo 0).map { it / 100f }.first { it == 0f || light.copy(alpha = it).compositeOver(behind).luminance() <= BRIGHT_ENOUGH }

    fun brightCloud(sky: Sky) = cloud(brightClouds, sky)
    fun darkCloud(sky: Sky) = cloud(darkClouds, sky)
    fun sunlight(sky: Sky) = lerp(sunlight, sunset, sky.twilight)

    /** Of a list with a day, a dark day and a night. */
    private fun cloud(colors: List<Color>, sky: Sky): Color {
        val color = lerp(colors[2], lerp(colors[0], colors[1], sky.gloom), sky.daylight)
        return if (darkTheme == null) color else lerp(color, darkTheme, DIMMED * sky.daylight)
    }

    companion object {
        private const val DIMMED = 0.38f

        /** To this luminance, the softer one of the two whites on the sky still has a contrast of 4.5. */
        const val READABLE = 0.162f

        /** A little less, because a phone does not have every colour between two. The contrast is 4.8 then. */
        private const val BRIGHT_ENOUGH = 0.15f
    }
}

internal fun smooth(from: Float, to: Float, value: Float): Float = ((value - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

@Composable
internal fun skyColors(): SkyColors {
    val resources = LocalResources.current
    val isDark = AppTheme.colors.isDark
    return remember(resources, isDark) { resources.skyColors(isDark) }
}

/** The widgets have them too, and draw them without Compose. */
internal fun Resources.skyColors(isDark: Boolean): SkyColors {
    fun color(id: Int) = Color(getColor(id, null))
    fun stops(@ArrayRes id: Int) = getIntArray(id).let { Stops(Color(it[0]), Color(it[1]), Color(it[2])) }
    return SkyColors(
        clearDay = stops(R.array.sky_clear_day),
        cloudyDay = stops(R.array.sky_cloudy_day),
        darkDay = stops(R.array.sky_dark_day),
        snowDay = stops(R.array.sky_snow_day),
        fogDay = stops(R.array.sky_fog_day),
        twilight = stops(R.array.sky_twilight),
        clearNight = stops(R.array.sky_clear_night),
        cloudyNight = stops(R.array.sky_cloudy_night),
        unknown = stops(R.array.sky_neutral),
        brightClouds = listOf(R.color.sky_cloud_bright_day, R.color.sky_cloud_bright_gloom, R.color.sky_cloud_bright_night).map(::color),
        darkClouds = listOf(R.color.sky_cloud_dark_day, R.color.sky_cloud_dark_gloom, R.color.sky_cloud_dark_night).map(::color),
        sunlight = color(R.color.sky_sunlight),
        sunset = color(R.color.sky_sunset),
        rain = color(R.color.sky_rain),
        snow = color(R.color.sky_snow),
        star = color(R.color.sky_star),
        lightning = color(R.color.sky_lightning),
        shade = color(R.color.sky_shade),
        darkTheme = if (isDark) color(R.color.dark_background) else null,
    )
}

/**
 * What stands directly on the sky. It is the same in both themes, because the sky has the colours of the weather. The letters have no soft
 * shadow: Android draws one with the processor for every letter, and that took several frames whenever the page began to scroll.
 */
@Immutable
internal class OnSky(val text: Color, val soft: Color, val button: Color, val dot: Color, val line: Color, val skeleton: Color)

/** Null when there is no sky, but the plain background of the theme. */
internal val LocalOnSky = compositionLocalOf<OnSky?> { null }

@Composable
internal fun onSky() = OnSky(
    text = colorResource(R.color.sky_text),
    soft = colorResource(R.color.sky_text_soft),
    button = colorResource(R.color.sky_button),
    dot = colorResource(R.color.sky_dot),
    line = colorResource(R.color.sky_line),
    skeleton = colorResource(R.color.sky_skeleton),
)

/** Cards let a little of the sky through. Only so much that all their texts can be read in front of every sky, see ThemeTokensTest. */
internal fun AppColors.onSky(): AppColors = copy(surface = cardOnSky)
