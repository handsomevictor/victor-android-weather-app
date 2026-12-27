package io.github.handsomevictor.weather.widget

import android.content.Context
import android.content.res.Configuration
import android.util.SizeF
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import java.util.Locale

/** Sizes that launchers have really reported, and the extremes that they allow. */
val WIDGET_SIZES: Map<WidgetKind, List<SizeF>> = mapOf(
    WidgetKind.Clock to listOf(
        360f to 300f, 360f to 196f, 360f to 92f, 360f to 404f, 309f to 411f, 309f to 270f, 309f to 127f, 309f to 555f, 368f to 343f, 283f to 393f,
        283f to 131f, 283f to 262f, 283f to 524f, 200f to 60f, 200f to 170f, 250f to 300f, 640f to 120f, 640f to 300f, 360f to 50f, 200f to 40f,
        // The launcher of AOSP with 5 columns, on two phones: 3, 4 and 5 columns with 3, 2 and 1 rows.
        212f to 396f, 283f to 396f, 355f to 396f, 212f to 259f, 212f to 122f, 283f to 122f, 355f to 122f,
        210f to 377f, 283f to 377f, 355f to 377f, 210f to 247f, 283f to 247f, 355f to 247f, 210f to 117f, 283f to 117f, 355f to 117f,
    ),
    WidgetKind.Square to listOf(172f to 196f, 172f to 92f, 151f to 270f, 151f to 127f, 130f to 262f, 110f to 110f, 130f to 60f, 260f to 280f, 130f to 40f, 138f to 259f, 138f to 122f, 212f to 122f, 212f to 259f, 138f to 247f, 138f to 117f),
    WidgetKind.Weather to listOf(172f to 92f, 151f to 127f, 130f to 131f, 110f to 50f, 260f to 92f, 110f to 40f, 260f to 40f, 138f to 122f, 212f to 122f, 212f to 92f, 260f to 127f, 138f to 117f, 210f to 117f),
).mapValues { (_, sizes) -> sizes.map { SizeF(it.first, it.second) } }

fun widgetContext(language: String = "zh", fontScale: Float = 1f, isDark: Boolean = false): Context =
    ApplicationProvider.getApplicationContext<Context>().let { app ->
        app.createConfigurationContext(
            Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
                this.fontScale = fontScale
                uiMode = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            },
        )
    }

fun WidgetContent.colder(degrees: Int) = copy(
    temperature = temperature?.minus(degrees),
    feelsLike = feelsLike?.minus(degrees),
    today = today?.run { copy(minTemperature = minTemperature?.minus(degrees), maxTemperature = maxTemperature?.minus(degrees)) },
    hours = hours.map { it.copy(hour = it.hour.copy(temperature = it.hour.temperature?.minus(degrees))) },
    days = days.map { it.copy(minTemperature = it.minTemperature?.minus(degrees), maxTemperature = it.maxTemperature?.minus(degrees)) },
)

/** Builds a widget as the launcher does and measures it. The clock shows a wide time and a long date. */
fun showWidget(
    kind: WidgetKind, size: SizeF, content: WidgetContent = sampleContent(), context: Context = widgetContext(), units: Units = Units(),
    systemColors: Boolean = false, quality: Float = 1f,
): View {
    val views = WidgetViews(context, widgetPalettes(context, systemColors), units, quality).build(kind, size, content)
    val view = views.apply(context, FrameLayout(context))
    if (kind != WidgetKind.Weather) view.findViewById<TextView>(R.id.widget_time).text = "20:08"
    view.measure(context, size)
    return view
}

fun View.measure(context: Context, size: SizeF) {
    val density = context.resources.displayMetrics.density
    fun exactly(dp: Float) = MeasureSpec.makeMeasureSpec((dp * density).toInt(), MeasureSpec.EXACTLY)
    measure(exactly(size.width), exactly(size.height))
    layout(0, 0, measuredWidth, measuredHeight)
}

fun View.visible(): List<View> = when {
    visibility != View.VISIBLE -> emptyList()
    this is ViewGroup -> listOf(this) + (0 until childCount).flatMap { getChildAt(it).visible() }
    else -> listOf(this)
}

/** Left, top, right and bottom inside the widget. Of a text only its letters, without the empty space above and below them. */
fun View.placeIn(root: View): List<Int> {
    var x = 0
    var y = 0
    var view = this
    while (view !== root) {
        x += view.left
        y += view.top
        view = view.parent as View
    }
    if (this !is TextView) return listOf(x, y, x + width, y + height)
    val line = y + baseline
    // Digits stand on the line. Chinese letters are higher and go below it.
    val isNumber = text.all { it.isDigit() || it in ":-°" }
    return listOf(x, line - ((if (isNumber) 0.7f else 0.8f) * textSize).toInt(), x + width, line + ((if (isNumber) 0f else 0.2f) * textSize).toInt())
}
