package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.SizeF
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.HoursGeometry
import io.github.handsomevictor.weather.domain.RainOutlook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.roundToInt

/** Which facts each size must have, see docs/04-widgets.md. This test looks at the pixels: a text that nobody can see is not there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xhdpi")
class WidgetFactsTest {
    /** @property hours how many must be there, each with its temperature, its chance of rain and its icon. */
    private class Wanted(val range: Boolean = false, val rain: Boolean = false, val feelsLike: Boolean = false, val wind: Boolean = false, val hours: Int = 0)

    private val everything = Wanted(range = true, rain = true, feelsLike = true, wind = true, hours = 8)

    /** The ink of one thing on the widget, and the box in which nothing else may be. In pixels. */
    private class Thing(val name: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val isPicture: Boolean = false)

    private fun View.drawn(): Bitmap = createBitmap(width, height).also { draw(Canvas(it)) }

    /** Everything that is wrong with one widget. */
    private fun problems(kind: WidgetKind, size: SizeF, wanted: Wanted, weather: SampleWeather, language: String, scale: Float, isDark: Boolean): List<String> {
        val context = widgetContext(language, scale, isDark)
        val density = context.resources.displayMetrics.density
        val palettes = widgetPalettes(context, systemColors = false)
        val palette = if (isDark) palettes.dark else palettes.light
        val content = sampleContent(weather = weather)
        val views = WidgetViews(context, palettes)
        val texts = views.texts(content)
        val plan = views.plan(kind, size, content, texts)
        val root = showWidget(kind, size, content, context)
        val name = "$kind $size $weather $language $scale ${if (isDark) "dark" else "light"}"
        val problems = mutableListOf<String>()
        val things = mutableListOf<Thing>()

        val shown = root.visible().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }
        for (view in shown) {
            val (left, top, right, bottom) = view.placeIn(root)
            things += Thing("'${view.text}'", left, top, right, bottom)
            if (view.layout.getEllipsisCount(0) > 0 || view.layout.getLineWidth(0) > view.width + 1) problems += "$name: '${view.text}' is cut off"
        }
        val icon = root.findViewById<View>(R.id.widget_icon)
        if (icon.visibility == View.VISIBLE) {
            val (left, top, right, bottom) = icon.placeIn(root)
            // The edges of the picture are empty.
            val edge = (right - left) / 8
            things += Thing("icon", left + edge, top + edge, right - edge, bottom - edge, isPicture = true)
        } else {
            problems += "$name: no icon"
        }
        val facts = texts.facts
        // "Thunderstorm with hail" in large letters fills a line. Where that leaves no room for all facts, the wind is the first one to go.
        val isTight = texts.condition!!.length > 20 && scale > 1.3f && size.width < 360 && size.height < 300
        // In a widget of two columns, that name is wider than the widget. Then only a screen reader says it.
        val isTooLong = texts.condition.length > 20 && scale > 1.3f && size.width < 200
        val must = listOfNotNull(
            texts.temperature, texts.condition.takeUnless { isTooLong }, texts.range.takeIf { wanted.range }, facts[0].text.takeIf { wanted.rain },
            facts[1].text.takeIf { wanted.feelsLike }, facts[2].text.takeIf { wanted.wind && !isTight },
        )
        for (text in must) if (shown.none { it.text.toString() == text }) problems += "$name: no '$text'"
        if (wanted.rain && facts[0].icon !in RAIN_ICONS) problems += "$name: '${facts[0].text}' is not about rain"
        // The date is another view when the phone and the app speak the same language.
        if (kind != WidgetKind.Weather && (shown.none { it.id == R.id.widget_time } || shown.none { it.id == R.id.widget_date_text || it.id == R.id.widget_date_clock })) {
            problems += "$name: no time or date"
        }

        // The hours are a picture. What must be in it comes from the forecast, and not from the texts that the widget has made.
        val picture = root.visible().firstOrNull { it.id == R.id.widget_hours } as? ImageView
        if (plan.hourCount < wanted.hours) problems += "$name: only ${plan.hourCount} hours"
        if (picture != null) {
            val (geometry, words) = views.hours(content, plan.hourCount, plan.hours!!)
            val (left, top) = picture.placeIn(root)
            fun add(text: String, start: Float, baseline: Float, size: Float, width: Float) {
                things += Thing(
                    text, left + (start * density).roundToInt(), top + ((baseline - HoursGeometry.DIGITS * size) * density).roundToInt(),
                    left + ((start + width) * density).roundToInt(), top + (baseline * density).roundToInt(),
                )
            }
            for ((i, x) in geometry.columns.withIndex()) {
                val hour = "hour $i"
                val number = "${weather.temperatures[i]}°"
                val baseline = geometry.numbers[i]
                val numberWidth = Type.width(number, geometry.numberSize, Type.MEDIUM)
                if (baseline == null || words.numbers[i] != number) problems += "$name: $hour has no temperature" else add("$hour $number", x - numberWidth / 2, baseline, geometry.numberSize, numberWidth)

                val chance = "${weather.chances[i]}%"
                val place = geometry.chances[i]
                if (place == null || words.chances[i] != chance) {
                    if (i < wanted.hours) problems += "$name: $hour has no chance of rain"
                } else {
                    val drop = if (place.drop == null) 0f else HoursPicture.DROP * geometry.textScale
                    add("$hour $chance", place.start + drop, place.baseline, geometry.chanceSize, Type.width(chance, geometry.chanceSize, HoursPicture.faceOfChance(content.hours[i].hour)))
                }
                val labelWidth = Type.width(words.labels[i], geometry.labelSize, Type.REGULAR)
                add("$hour ${words.labels[i]}", x - labelWidth / 2, geometry.labels, geometry.labelSize, labelWidth)
                fun pixel(dp: Float) = (dp * density).roundToInt()
                val inside = geometry.iconSize / 8
                things += Thing(
                    "$hour icon", left + pixel(x - geometry.iconSize / 2 + inside), top + pixel(geometry.iconTop + inside),
                    left + pixel(x + geometry.iconSize / 2 - inside), top + pixel(geometry.iconTop + geometry.iconSize - inside), isPicture = true,
                )
            }
        }

        for ((i, a) in things.withIndex()) {
            if (a.left < 0 || a.top < 0 || a.right > root.width || a.bottom > root.height) problems += "$name: ${a.name} is outside"
            for (b in things.drop(i + 1)) if (minOf(a.right, b.right) - maxOf(a.left, b.left) > 1 && minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) > 1) problems += "$name: ${a.name} on ${b.name}"
        }

        // The same widget without its texts and icons. Where both are different, there is ink.
        val drawn = root.drawn()
        if (picture != null) {
            val (geometry, _) = views.hours(content, plan.hourCount, plan.hours!!)
            val nothing = List(plan.hourCount) { null }
            val hours = content.hours.take(plan.hourCount).map { it.copy(condition = null) }
            picture.setImageBitmap(HoursPicture(geometry, hours, HourTexts(nothing, nothing, List(plan.hourCount) { "" }), palette).draw(density))
        }
        (shown + icon).forEach { it.visibility = View.INVISIBLE }
        val behind = root.drawn()
        for (thing in things) {
            val (ink, contrast) = drawn.inkOn(behind, thing)
            if (ink < if (thing.isPicture) 0.2 else 0.05) problems += "$name: ${thing.name} is not to be seen, only $ink ink"
            if (!thing.isPicture && contrast < 4.5) problems += "$name: ${thing.name} has only a contrast of $contrast"
        }
        return problems
    }

    /** How much of its box has ink, and the contrast of the strongest ink with the worst pixel behind the box. */
    private fun Bitmap.inkOn(behind: Bitmap, thing: Thing): Pair<Double, Double> {
        val (left, top) = maxOf(thing.left, 0) to maxOf(thing.top, 0)
        val (width, height) = minOf(thing.right, this.width) - left to minOf(thing.bottom, this.height) - top
        if (width <= 0 || height <= 0) return 0.0 to 0.0
        fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, left, top, width, height) }
        val (with, without) = pixels() to behind.pixels()
        val ink = with.indices.filter { with[it] != without[it] }
        if (ink.isEmpty()) return 0.0 to 0.0
        // All letters are bright. Their thin edges are not.
        val letter = ink.map { with[it] }.distinct().maxBy { ColorUtils.calculateLuminance(it) }
        val worst = without.distinct().maxBy { ColorUtils.calculateLuminance(it) }
        return ink.size.toDouble() / with.size to ColorUtils.calculateContrast(letter or OPAQUE, worst or OPAQUE)
    }

    private fun check(sizes: Map<Pair<WidgetKind, SizeF>, (scale: Float) -> Wanted>, weathers: List<SampleWeather> = SampleWeather.entries, themes: List<Boolean> = listOf(false, true)) {
        val found = sizes.flatMap { (widget, wanted) ->
            val (kind, size) = widget
            weathers.flatMap { weather ->
                listOf("zh", "en").flatMap { language ->
                    listOf(1f, 2f).flatMap { scale -> themes.flatMap { isDark -> problems(kind, size, wanted(scale), weather, language, scale, isDark) } }
                }
            }
        }
        assertEquals("", found.joinToString("\n"))
    }

    @Test
    fun `4x3 shows all facts, in any weather, language, font size and theme`() = check(mapOf((WidgetKind.Clock to SizeF(360f, 300f)) to { everything }))

    /** At 200 % the wind can be missing, see docs/04-widgets.md. Rain never is. */
    @Test
    fun `4x2 always has the rain and the hours, and with a normal font everything`() =
        check(mapOf((WidgetKind.Clock to SizeF(360f, 196f)) to { scale -> if (scale == 1f) everything else Wanted(range = true, rain = true, hours = 8) }))

    @Test
    fun `the small widgets show what the document says`() = check(
        mapOf(
            (WidgetKind.Clock to SizeF(360f, 92f)) to { Wanted() },
            (WidgetKind.Square to SizeF(172f, 196f)) to { scale -> Wanted(range = scale == 1f, rain = scale == 1f) },
            (WidgetKind.Weather to SizeF(172f, 92f)) to { Wanted() },
        ),
    )

    /** Launchers with 4 and with 5 columns. All of these places are narrower than 360 dp. */
    @Test
    fun `real home screens have all facts too`() = check(
        listOf(283f to 396f, 283f to 262f, 283f to 247f, 355f to 247f, 309f to 411f, 309f to 270f).associate { (width, height) ->
            // With a font of 200 %, 8 hours beside each other would be too small to read.
            (WidgetKind.Clock to SizeF(width, height)) to { scale -> Wanted(range = true, rain = true, feelsLike = true, wind = true, hours = if (scale == 1f) 8 else 6) }
        },
        themes = listOf(false),
    )

    /** Only the plan, without drawing it: so there is time for all sizes between those of the other tests. */
    @Test
    fun `in all sizes the facts that matter come before the others`() {
        for (language in listOf("zh", "en")) for (scale in listOf(1f, 1.15f, 1.3f)) for (weather in SampleWeather.entries) {
            val context = widgetContext(language, scale)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            val content = sampleContent(weather = weather)
            val texts = views.texts(content)
            for (width in 200..640 step 11) for (height in 92..600 step 13) {
                val name = "$language $scale $weather $width x $height"
                val plan = views.plan(WidgetKind.Clock, SizeF(width.toFloat(), height.toFloat()), content, texts)
                // Rain in few words is still rain.
                val row = plan.facts?.facts.orEmpty().mapNotNull { fact -> texts.facts.find { fact == it || fact == it.shorter() } }
                val important = texts.facts.filter { it.isImportant }
                // In their order, and nothing else before all of them are there.
                assertEquals(name, important.take(row.count { it.isImportant }), row.filter { it.isImportant })
                assertTrue("$name: ${row.map { it.text }}", row.all { it.isImportant } || row.containsAll(important))
                // A name that is as wide as the widget needs a line of its own.
                val hasLongName = texts.condition!!.length > 20 && width < 360
                if (width >= 283 && height >= if (hasLongName) 247 else 196) assertTrue("$name: no rain in ${row.map { it.text }}", important[0] in row)
                if (width >= 283 && height >= if (hasLongName) 300 else 247) assertTrue("$name: only ${row.map { it.text }}", row.containsAll(important))
                if (width < 283 || height < 196) continue

                // All percentages are there, or none of them.
                val (geometry, words) = views.hours(content, plan.hourCount, plan.hours!!)
                assertTrue("$name: ${plan.hourCount} hours", plan.hourCount >= if (scale <= 1.15f) 7 else 6)
                assertEquals(name, List(plan.hourCount) { "${weather.chances[it]}%" }, words.chances.zip(geometry.chances) { text, place -> text.takeIf { place != null } })
                assertTrue(name, geometry.numbers.none { it == null })
            }
        }
    }

    /** "Chance of rain or snow 98%" is wider than two columns. It once made place for "feels like" and the wind, while it was raining. */
    @Test
    fun `a narrow widget says the rain with fewer words, and not without them`() {
        val showers = sampleContent().run { RainOutlook.OnAndOff(now + Duration.ofHours(2), now + Duration.ofHours(5)) }
        for (language in listOf("zh", "en")) for (scale in listOf(1f, 1.15f, 1.3f)) for (snow in listOf(false, true)) for (rain in listOf(RainOutlook.Possible(98), showers)) {
            val context = widgetContext(language, scale)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            val content = sampleContent().run { copy(rain = rain, isSnow = snow, hours = hours.map { it.copy(hour = it.hour.copy(canSnow = snow)) }) }
            val texts = views.texts(content)
            // The smallest places for two columns, and those of AOSP with five columns.
            for ((kind, width, height) in listOf(Triple(WidgetKind.Square, 172, 196), Triple(WidgetKind.Square, 181, 340), Triple(WidgetKind.Weather, 181, 160))) {
                val plan = views.plan(kind, SizeF(width.toFloat(), height.toFloat()), content, texts)
                val facts = plan.facts?.facts.orEmpty()
                // In large letters, a low widget has no line for any fact.
                if (scale > 1f && facts.isEmpty()) continue
                assertTrue("$kind $width x $height $language $scale $rain snow $snow: ${facts.map { it.text }}", facts.any { it.icon in RAIN_ICONS })
            }
            // Where there is room for all words, all of them are there.
            assertEquals(texts.facts.take(3), views.plan(WidgetKind.Clock, SizeF(640f, 396f), content, texts).facts!!.facts.take(3))
        }
    }

    private companion object {
        val RAIN_ICONS = setOf(R.drawable.ic_drop_small, R.drawable.ic_drop_empty_small, R.drawable.ic_snow_small)
        const val OPAQUE = 0xFF shl 24
    }
}
