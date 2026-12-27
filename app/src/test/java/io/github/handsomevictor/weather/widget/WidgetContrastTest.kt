package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.SizeF
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.HoursGeometry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the widgets without their texts and looks at every pixel where a text would be. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xhdpi")
class WidgetContrastTest {
    private class Text(val name: String, @param:ColorInt val color: Int, val place: List<Int>)

    /** The lowest contrast between a text and one of the pixels behind it. */
    private fun Bitmap.contrast(text: Text): Double {
        val (left, top, right, bottom) = text.place
        val width = minOf(right, this.width) - maxOf(left, 0)
        val height = minOf(bottom, this.height) - maxOf(top, 0)
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, maxOf(left, 0), maxOf(top, 0), width, height)
        // Only the darkest and the brightest pixel can be the worst one.
        val sorted = pixels.toSet().sortedBy { ColorUtils.calculateLuminance(it) }
        return listOf(sorted.first(), sorted.last()).minOf { ColorUtils.calculateContrast(text.color, it or (0xFF shl 24)) }
    }

    private fun check(kind: WidgetKind, size: SizeF, content: WidgetContent, language: String, isDark: Boolean, systemColors: Boolean = false): List<String> {
        val context = widgetContext(language, isDark = isDark)
        val density = context.resources.displayMetrics.density
        val palettes = widgetPalettes(context, systemColors)
        val palette = (if (isDark) palettes.dark else palettes.light).let { if (content.state == WidgetState.Stale) it.stale() else it }
        val views = WidgetViews(context, palettes)
        val root = showWidget(kind, size, content, context, systemColors = systemColors)
        val texts = root.visible().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }
            .map { Text(it.text.toString(), it.currentTextColor, it.placeIn(root)) }.toMutableList()

        // The texts in the picture of the hours, and the same picture without them.
        val plan = views.plan(kind, size, content)
        val picture = root.visible().firstOrNull { it.id == R.id.widget_hours } as? ImageView
        if (picture != null) {
            val (geometry, words) = views.hours(content, plan.hourCount, plan.hours!!)
            val nothing = List(plan.hourCount) { null }
            val textless = HoursPicture(geometry, content.hours.take(plan.hourCount), HourTexts(nothing, nothing, List(plan.hourCount) { "" }), palette)
            picture.setImageBitmap(textless.draw(density))
            val (left, top) = picture.placeIn(root)
            fun add(text: String?, start: Float, baseline: Float?, size: Float, color: Int) {
                if (text == null || baseline == null) return
                fun pixel(dp: Float) = (dp * density).toInt()
                val end = start + Type.width(text, size, Type.MEDIUM)
                texts += Text(text, color, listOf(left + pixel(start), top + pixel(baseline - HoursGeometry.DIGITS * size), left + pixel(end), top + pixel(baseline)))
            }
            fun inTheMiddle(text: String?, middle: Float, baseline: Float?, size: Float, color: Int) =
                add(text, middle - Type.width(text.orEmpty(), size, Type.MEDIUM) / 2, baseline, size, color)
            for ((i, x) in geometry.columns.withIndex()) {
                inTheMiddle(words.numbers[i], x, geometry.numbers[i], geometry.numberSize, palette.text)
                geometry.chances[i]?.let { place ->
                    val start = place.start + if (place.drop == null) 0f else HoursPicture.DROP * geometry.textScale
                    add(words.chances[i], start, place.baseline, geometry.chanceSize, if (words.chances[i] == "0%") palette.softText else palette.chance)
                }
                inTheMiddle(words.labels[i], x, geometry.labels, geometry.labelSize, if (i == 0) palette.text else palette.softText)
            }
        }
        root.visible().filterIsInstance<TextView>().forEach { it.visibility = View.INVISIBLE }
        val behind = createBitmap(root.width, root.height).also { root.draw(Canvas(it)) }
        val name = "$kind $size ${content.state} ${content.condition} ${if (isDark) "dark" else "light"}"
        return texts.map { it to behind.contrast(it) }.filter { it.second < 4.5 }.map { (text, contrast) -> "$name '${text.name}' has $contrast" }
    }

    private val sizes = listOf(
        WidgetKind.Clock to SizeF(360f, 300f), WidgetKind.Clock to SizeF(309f, 411f), WidgetKind.Clock to SizeF(360f, 196f), WidgetKind.Clock to SizeF(360f, 92f),
        WidgetKind.Square to SizeF(151f, 270f), WidgetKind.Weather to SizeF(172f, 92f),
    )

    @Test
    fun `every text is readable in every weather, also the small ones`() {
        val tooLow = SampleWeather.entries.flatMap { weather ->
            sizes.flatMap { (kind, size) -> listOf(false, true).flatMap { check(kind, size, sampleContent(weather = weather), if (it) "en" else "zh", isDark = it) } }
        }
        assertEquals(emptyList<String>(), tooLow)
    }

    @Test
    fun `old data, the empty states and the colours of the system are readable too`() {
        val tooLow = listOf(false, true).flatMap { isDark ->
            sizes.flatMap { (kind, size) ->
                WidgetState.entries.flatMap { check(kind, size, sampleContent(it), "zh", isDark) } +
                    listOf(WidgetState.Fresh, WidgetState.Stale).flatMap { check(kind, size, sampleContent(it, SampleWeather.Snow), "en", isDark, systemColors = true) }
            }
        }
        assertEquals(emptyList<String>(), tooLow)
    }

    /** The sky has to know where the texts are. */
    @Test
    fun `no drop, flake or star is behind letters`() {
        for (weather in listOf(SampleWeather.Rain, SampleWeather.Snow, SampleWeather.ClearNight)) for ((kind, size) in sizes + (WidgetKind.Clock to SizeF(212f, 396f))) for (language in listOf("zh", "en")) {
            val name = "$weather $kind $size $language"
            val context = widgetContext(language)
            val palettes = widgetPalettes(context, systemColors = false)
            val views = WidgetViews(context, palettes)
            val content = sampleContent(weather = weather)
            val plan = views.plan(kind, size, content)
            val hours = plan.hours?.let { views.hours(content, plan.hourCount, it) }
            val letters = plan.textBoxes(views.texts(content), hours)

            // All views with texts are in the list, and all texts in the picture of the hours.
            val density = context.resources.displayMetrics.density
            val root = showWidget(kind, size, content, context)
            // The clock and its date show another moment.
            val shown = root.visible().filterIsInstance<TextView>().filter { it.text.isNotEmpty() && it.id != R.id.widget_time && it.id != R.id.widget_date_clock }
            for (view in shown) {
                val (left, top, right, bottom) = view.placeIn(root).map { it / density }
                // A view can be wider than its text.
                val end = minOf(right, left + Type.width(view.text.toString(), view.textSize / density, Type.REGULAR))
                val isKnown = letters.any { left >= it.left - 1 && top >= it.top - 1 && end <= it.left + it.width + 1 && bottom <= it.bottom + 1 }
                assertEquals("$name '${view.text}' at $left $top $end $bottom", true, isKnown)
            }
            val inHours = hours?.second?.run { numbers.size + labels.size + hours.first.chances.count { it != null } } ?: 0
            assertEquals(name, inHours, letters.count { box -> plan.hours?.let { box.top >= it.top - 3 && box.bottom <= it.bottom + 3 && box.left >= it.left - 1 && box.left + box.width <= it.left + it.width + 1 } == true })

            val sky = palettes.skies!!.first
            fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
            val real = sky.draw(content.sky, size.width, size.height, letters = letters)
            val found = real.pixels()
            // When everything is a text, there are only air and clouds.
            val calm = sky.draw(content.sky, size.width, size.height, letters = listOf(Box(0f, 0f, size.width, size.height))).pixels()
            var isEmpty = true
            for (i in found.indices) {
                if (found[i] == calm[i]) continue
                isEmpty = false
                val x = (i % real.width + 0.5f) * size.width / real.width
                val y = (i / real.width + 0.5f) * size.height / real.height
                assertEquals("$name at $x $y", null, letters.firstOrNull { x > it.left && x < it.left + it.width && y > it.top && y < it.bottom })
            }
            if (size.height > 150) assertEquals("$name: it still rains", false, isEmpty)
        }
    }

    /** The clouds and the drops are somewhere else in every size. */
    @Test
    fun `no pixel of a sky is brighter than white texts allow`() {
        for (isDark in listOf(false, true)) {
            val palettes = widgetPalettes(widgetContext(isDark = isDark), systemColors = false)
            val sky = palettes.skies!!.run { if (isDark) second else first }
            for (weather in SampleWeather.entries) for (size in listOf(SizeF(360f, 300f), SizeF(200f, 110f), SizeF(640f, 300f))) {
                val picture = sky.draw(sampleContent(weather = weather).sky, size.width, size.height)
                val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
                val brightest = pixels.toSet().maxBy { ColorUtils.calculateLuminance(it) }
                for (text in listOf(palettes.light.text, palettes.light.softText, palettes.light.chance)) {
                    val contrast = ColorUtils.calculateContrast(text, brightest)
                    assertEquals("$weather $size: $contrast", true, contrast >= 4.5)
                }
            }
        }
    }
}
