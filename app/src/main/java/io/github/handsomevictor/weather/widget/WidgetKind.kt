package io.github.handsomevictor.weather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import androidx.annotation.StringRes
import androidx.core.os.BundleCompat
import io.github.handsomevictor.weather.R

/** The three entries in the list of widgets of the launcher. */
enum class WidgetKind(
    val provider: Class<out AppWidgetProvider>,
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
    /** How large a new one is, in dp. */
    val initial: SizeF,
) {
    Clock(ClockWidget::class.java, R.string.widget_clock_name, R.string.widget_clock_description, SizeF(360f, 300f)),
    Square(SquareWidget::class.java, R.string.widget_square_name, R.string.widget_square_description, SizeF(172f, 196f)),
    Weather(WeatherWidget::class.java, R.string.widget_weather_name, R.string.widget_weather_description, SizeF(172f, 92f)),
    ;

    /** The sizes that the launcher really uses, usually one for each orientation. */
    fun sizes(options: Bundle): List<SizeF> {
        val reported = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
        if (reported.isNotEmpty()) return reported.take(MAX_SIZES)
        // Older launchers only give the limits: narrow and high in portrait, wide and low in landscape.
        fun option(key: String) = options.getInt(key).toFloat()
        return listOf(
            SizeF(option(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), option(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
            SizeF(option(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), option(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
        ).filter { it.width > 0 && it.height > 0 }.distinct().ifEmpty { listOf(initial) }
    }

    private companion object {
        /** Android accepts no more than 16 in one RemoteViews. */
        const val MAX_SIZES = 16
    }
}

/** The widgets on the home screen with what they are. */
fun AppWidgetManager.widgets(context: Context): Map<Int, WidgetKind> = WidgetKind.entries
    .flatMap { kind -> getAppWidgetIds(ComponentName(context, kind.provider)).map { it to kind } }.toMap()
