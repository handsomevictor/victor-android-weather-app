package io.github.handsomevictor.weather.widget

import android.content.Context
import androidx.annotation.ColorInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.ColorUtils
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.weather.sky.Stops
import io.github.handsomevictor.weather.ui.weather.sky.skyColors

/** The colours of what is on a widget, in one theme. */
data class WidgetPalette(
    /** The background where there is no sky, and what is seen until the sky is there. */
    @param:ColorInt val surface: Int,
    @param:ColorInt val text: Int,
    @param:ColorInt val softText: Int,
    /** The only colour of old data. */
    @param:ColorInt val staleText: Int,
    /** The line of the temperature, and the warm end of the bars of the days. */
    @param:ColorInt val temperature: Int,
    @param:ColorInt val cold: Int,
    /** Below the line of the temperature, where it is strongest. */
    @param:ColorInt val area: Int,
    @param:ColorInt val rain: Int,
    /** Percentages. */
    @param:ColorInt val chance: Int,
    /** Thin lines, and what lies under the bars of the days. */
    @param:ColorInt val line: Int,
    /** Stands in for what is not loaded yet. */
    @param:ColorInt val skeleton: Int,
    val icons: IconColors,
) {
    /** For 3 to 12 hours old data: everything in one grey. */
    fun stale(): WidgetPalette = copy(
        text = staleText, softText = staleText, temperature = staleText, cold = staleText, area = ColorUtils.setAlphaComponent(staleText, 0x2E), chance = staleText,
        rain = ColorUtils.setAlphaComponent(staleText, 0x80),
        icons = IconColors.plain(staleText, behind = ColorUtils.setAlphaComponent(staleText, 0x80)),
    )
}

/** Both themes, because a widget carries both. Android switches between them without the app. */
class WidgetPalettes internal constructor(
    val light: WidgetPalette,
    val dark: WidgetPalette,
    /** The pictures behind them. Null for a plain surface. */
    internal val skies: Pair<SkyPicture, SkyPicture>?,
)

/** @param systemColors use the colours that Android makes from the wallpaper, on a plain surface. */
fun widgetPalettes(context: Context, systemColors: Boolean): WidgetPalettes {
    fun color(id: Int) = context.getColor(id)
    if (systemColors) {
        fun palette(surface: Int, text: Int, soft: Int, stale: Int, rain: Int, warm: Int, line: Int, cloud: Int, behind: Int) = WidgetPalette(
            color(surface), color(text), color(soft), color(stale), temperature = color(warm), cold = color(rain),
            area = ColorUtils.setAlphaComponent(color(warm), 0x38), rain = color(rain), chance = color(rain),
            line = color(line), skeleton = color(line),
            icons = IconColors(
                sunTop = color(warm), sun = color(warm), moon = color(warm), cloudTop = color(cloud), cloud = color(cloud), cloudBehind = color(behind),
                drop = color(rain), flake = color(rain), bolt = color(warm),
            ),
        )
        return WidgetPalettes(
            light = palette(
                android.R.color.system_neutral1_50, android.R.color.system_neutral1_900, android.R.color.system_neutral2_700,
                android.R.color.system_neutral2_600, android.R.color.system_accent1_600, android.R.color.system_accent3_600,
                android.R.color.system_neutral2_200, android.R.color.system_neutral2_500, android.R.color.system_neutral2_300,
            ),
            dark = palette(
                android.R.color.system_neutral1_900, android.R.color.system_neutral1_50, android.R.color.system_neutral2_200,
                android.R.color.system_neutral2_400, android.R.color.system_accent1_200, android.R.color.system_accent3_200,
                android.R.color.system_neutral2_700, android.R.color.system_neutral2_200, android.R.color.system_neutral2_500,
            ),
            skies = null,
        )
    }
    // White on every sky, as in the app. Only the sky is darker in the dark theme.
    val neutral = context.resources.getIntArray(R.array.sky_neutral).map(::Color)
    val onSky = WidgetPalette(
        surface = color(R.color.widget_surface), text = color(R.color.sky_text), softText = color(R.color.sky_text_soft),
        staleText = color(R.color.sky_stale), temperature = color(R.color.sky_curve), cold = color(R.color.sky_cold), area = color(R.color.sky_area), rain = color(R.color.sky_bar),
        chance = color(R.color.sky_chance), line = color(R.color.sky_line), skeleton = color(R.color.sky_skeleton),
        icons = IconColors(
            color(R.color.sky_icon_sun_top), color(R.color.sky_icon_sun), color(R.color.sky_icon_moon), color(R.color.sky_icon_cloud_top),
            color(R.color.sky_icon_cloud), color(R.color.sky_icon_cloud_behind), color(R.color.sky_icon_drop), color(R.color.sky_icon_flake),
            color(R.color.sky_icon_bolt),
        ),
    )
    val stops = Stops(neutral[0], neutral[1], neutral[2])
    val night = Color(color(R.color.dark_background))
    return WidgetPalettes(
        onSky, onSky,
        skies = SkyPicture(context.resources.skyColors(isDark = false), stops) to
            SkyPicture(context.resources.skyColors(isDark = true), stops.map { lerp(it, night, 0.38f) }),
    )
}
