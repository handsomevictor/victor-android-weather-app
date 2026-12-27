package io.github.handsomevictor.weather.widget

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextClock
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.domain.HoursGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from
import java.time.Duration
import kotlin.math.abs
import kotlin.math.min

/** Builds the widgets as the launcher does and measures them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxhdpi")
class WidgetViewsTest {
    private val fourByThree = SizeF(360f, 300f)
    private val fourByFour = SizeF(360f, 404f)
    private val fahrenheit = Units(TemperatureUnit.Fahrenheit, WindUnit.MetersPerSecond)

    private fun everyWidget(
        contexts: List<Context>, weathers: List<SampleWeather> = listOf(SampleWeather.Showers), colder: Int = 0, units: Units = Units(), check: (String, View) -> Unit,
    ) {
        for (context in contexts) for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) for (state in WidgetState.entries) for (weather in weathers) {
            if (weather != weathers.first() && state != WidgetState.Fresh) continue
            val configuration = context.resources.configuration
            val name = "$kind $size $state $weather ${configuration.locales[0]} ${configuration.fontScale} -$colder $units"
            check(name, showWidget(kind, size, sampleContent(state, weather).colder(colder), context, units, quality = 0.2f))
        }
    }

    private fun View.texts() = visible().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }

    private fun checkTexts(name: String, root: View) {
        val texts = root.texts()
        for (text in texts) {
            val line = text.layout ?: error("$name: no layout for '${text.text}'")
            assertEquals("$name: '${text.text}'", 0, line.getEllipsisCount(0))
            assertEquals("$name: '${text.text}' in ${text.width}", text.text.length, line.getLineEnd(min(line.lineCount, text.maxLines) - 1))
            assertTrue("$name: '${text.text}' needs ${line.getLineWidth(0)} of ${text.width}", line.getLineWidth(0) <= text.width + 1)
            val (left, top, right, bottom) = text.placeIn(root)
            // Beside the round corners there is more space anyway.
            assertTrue("$name: '${text.text}' at $left $top $right $bottom", left >= 20 && top >= 18 && right <= root.width - 20 && bottom <= root.height - 18)
        }
        // Texts, icons and the picture of the hours have space between each other. The empty edges of an icon may lie below a text.
        val things = texts + root.visible().filter { it.id == R.id.widget_hours || it.id == R.id.widget_line || it.id == R.id.widget_icon }
        for ((index, first) in things.withIndex()) for (second in things.drop(index + 1)) {
            val (a, b) = first.placeIn(root) to second.placeIn(root)
            val edge = if (first.id == R.id.widget_icon || second.id == R.id.widget_icon) first.width.coerceAtMost(second.width) / 8 else 0
            val across = minOf(a[2], b[2]) - maxOf(a[0], b[0])
            val down = minOf(a[3], b[3]) - maxOf(a[1], b[1])
            fun name(view: View) = (view as? TextView)?.text ?: view.resources.getResourceEntryName(view.id)
            assertTrue("$name: '${name(first)}' $a and '${name(second)}' $b", across <= edge || down <= edge)
        }
    }

    @Test
    fun `no text is cut off and nothing touches, in any size, language, font size and state`() =
        everyWidget(listOf(widgetContext("zh"), widgetContext("en"), widgetContext("zh", 1.3f), widgetContext("en", 2f)), check = ::checkTexts)

    @Test
    fun `no text is cut off in any weather`() =
        everyWidget(listOf(widgetContext("zh"), widgetContext("en", 1.3f)), SampleWeather.entries, check = ::checkTexts)

    /** 46 degrees Celsius are 115 degrees Fahrenheit: one digit more. */
    @Test
    fun `no text is cut off in great cold and heat`() {
        everyWidget(listOf(widgetContext("zh"), widgetContext("en", 2f)), colder = 45, check = ::checkTexts)
        for (colder in listOf(-40, 45)) everyWidget(listOf(widgetContext("zh"), widgetContext("en", 1.3f)), colder = colder, units = fahrenheit, check = ::checkTexts)
    }

    @Test
    fun `every size shows as much as fits`() {
        fun View.has(id: Int) = findViewById<View>(id)?.visibility == View.VISIBLE
        fun View.facts() = visible().count { it.id == R.id.widget_fact }
        fun View.days() = visible().count { it.id == R.id.widget_day }
        fun hours(kind: WidgetKind, size: SizeF, context: Context) = WidgetViews(context, widgetPalettes(context, false)).plan(kind, size, sampleContent()).run { if (hours == null) 0 else hourCount }
        // Facts, hours, days.
        val wanted = mapOf(
            WidgetKind.Clock to mapOf(
                (360f to 404f) to Triple(4, 8, 3), (360f to 300f) to Triple(4, 8, 0), (360f to 196f) to Triple(4, 8, 0), (360f to 92f) to Triple(0, 4, 0),
                (309f to 555f) to Triple(3, 8, 5), (309f to 411f) to Triple(3, 8, 4), (309f to 270f) to Triple(3, 8, 0), (309f to 127f) to Triple(0, 8, 0),
                (200f to 60f) to Triple(0, 0, 0), (640f to 300f) to Triple(4, 12, 0),
            ),
            WidgetKind.Square to mapOf((172f to 196f) to Triple(2, 0, 0), (151f to 270f) to Triple(2, 4, 0), (260f to 280f) to Triple(3, 8, 0), (172f to 92f) to Triple(0, 0, 0)),
            WidgetKind.Weather to mapOf((172f to 92f) to Triple(1, 0, 0), (151f to 127f) to Triple(0, 4, 0), (260f to 92f) to Triple(0, 5, 0)),
        )
        val context = widgetContext("zh")
        val found = wanted.mapValues { (kind, sizes) ->
            sizes.mapValues { (pair, _) ->
                val size = SizeF(pair.first, pair.second)
                val root = showWidget(kind, size, context = context)
                val name = "$kind $size"
                // These are always there.
                assertTrue(name, root.has(R.id.widget_icon) && root.has(R.id.widget_temperature) && root.has(R.id.widget_condition))
                assertEquals(name, kind != WidgetKind.Weather, root.has(R.id.widget_time) && root.has(R.id.widget_date_text))
                if (size.width >= 170 && size.height > 92) assertTrue(name, root.has(R.id.widget_range))
                Triple(root.facts(), if (root.has(R.id.widget_hours)) hours(kind, size, context) else 0, root.days())
            }
        }
        assertEquals(wanted, found)
    }

    /** Also in the cold, when the temperature is wider. */
    @Test
    fun `a square of three columns has no empty half`() {
        for (language in listOf("zh", "en")) for (weather in SampleWeather.entries) for ((width, height) in listOf(212f to 259f, 260f to 280f)) {
            // Its name alone fills a line, see below.
            if (language == "en" && weather == SampleWeather.Storm) continue
            val context = widgetContext(language)
            val plan = WidgetViews(context, widgetPalettes(context, false)).plan(WidgetKind.Square, SizeF(width, height), sampleContent(weather = weather))
            assertEquals("$language $weather $width x $height", WidgetPlan.Shape.Panel, plan.shape)
        }
    }

    /** In one row, only launchers with 4 columns or more have room for the English texts too. */
    @Test
    fun `a clock in one row of the launcher has hours in both languages`() {
        for (language in listOf("zh", "en")) for (weather in SampleWeather.entries) for ((width, height) in listOf(360f to 92f, 309f to 127f, 283f to 122f, 355f to 122f, 283f to 117f, 355f to 117f)) {
            // "Thunderstorm with hail" needs so much room that the range gets a line of its own.
            if (language == "en" && weather == SampleWeather.Storm) continue
            val context = widgetContext(language)
            val plan = WidgetViews(context, widgetPalettes(context, false)).plan(WidgetKind.Clock, SizeF(width, height), sampleContent(weather = weather))
            assertTrue("$language $weather $width x $height: ${plan.hourCount}", plan.hours != null && plan.hourCount >= if (height > 100) 7 else 3)
        }
    }

    /**
     * Whoever makes a widget larger must not lose anything. Some exceptions, where something that says more has room for the first time: the
     * small facts can make room for the hours, they and the range for a long name of the weather, a less important fact for the rain or "feels
     * like", and the percentages for more hours, when these move from the side to a row of their own. They come back in the next larger sizes.
     */
    @Test
    fun `a larger widget never shows less`() {
        for ((language, scale) in listOf("zh" to 1f, "en" to 1f, "zh" to 1.3f, "en" to 1.3f)) for (weather in listOf(SampleWeather.Showers, SampleWeather.ClearNight)) {
            val context = widgetContext(language, scale)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            val content = sampleContent(weather = weather)
            val texts = views.texts(content)
            for ((kind, limits) in listOf(WidgetKind.Clock to SizeF(640f, 600f), WidgetKind.Square to SizeF(300f, 330f), WidgetKind.Weather to SizeF(300f, 200f))) {
                fun shown(width: Int, height: Int): Pair<Set<String>, Pair<Int, Int>> {
                    val plan = views.plan(kind, SizeF(width.toFloat(), height.toFloat()), content, texts)
                    // Rain in few words is still rain.
                    val row = plan.facts?.facts.orEmpty().map { fact -> texts.facts.find { fact == it.shorter() } ?: fact }
                    val parts = mapOf(
                        "date" to (plan.date != null), "condition" to (plan.condition != null || row.any { it.text == texts.condition }),
                        "range" to (plan.range != null || row.any { it.text == texts.range }), "facts" to row.any { it in texts.facts },
                        "hours" to (plan.hours != null), "days" to (plan.days != null),
                        "rain" to (texts.facts[0] in row), "feels like" to (texts.facts[1] in row), "wind" to (texts.facts[2] in row),
                        "chances" to (plan.hours != null && plan.hours.height + 0.01f >= HoursGeometry.heightWithChances(scale)),
                    )
                    return parts.filterValues { it }.keys to (plan.hourCount to (plan.days?.count ?: 0))
                }
                val widths = (if (kind == WidgetKind.Clock) 200 else 110)..limits.width.toInt() step 9
                val heights = 40..limits.height.toInt() step 6
                val all = widths.associateWith { width -> heights.associateWith { height -> shown(width, height) } }
                for (width in widths) for (height in heights) for ((larger, name) in listOf(all[width + 9]?.get(height) to "wider", all.getValue(width)[height + 6] to "higher")) {
                    if (larger == null) continue
                    val (parts, counts) = all.getValue(width).getValue(height)
                    fun isNew(part: String) = part in larger.first && part !in parts
                    val facts = setOf("facts", "rain", "feels like", "wind")
                    val allowed = (if (isNew("hours")) facts else emptySet()) + (if (isNew("condition")) facts + "range" else emptySet()) +
                        // In a very narrow widget, the sentence about rain alone is too long, and in large letters "feels like" too.
                        (if (isNew("rain")) setOf("feels like", "wind") else emptySet()) + if (isNew("feels like")) setOf("wind") else emptySet()
                    val moreHours = if (counts.first > 0 && larger.second.first > counts.first) setOf("chances") else emptySet()
                    val lost = parts - larger.first - allowed - moreHours
                    val where = "$kind $width x $height $language $scale $weather, one step $name"
                    assertEquals("$where: $parts, then ${larger.first}", emptySet<String>(), lost)
                    assertTrue("$where: $counts, then ${larger.second}", larger.second.first >= counts.first && larger.second.second >= counts.second)
                }
            }
        }
    }

    @Test
    fun `texts stand exactly where the plan has them`() {
        for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) {
            val context = widgetContext("zh")
            val density = context.resources.displayMetrics.density
            val plan = WidgetViews(context, widgetPalettes(context, systemColors = false)).plan(kind, size, sampleContent())
            val root = showWidget(kind, size, context = context)
            for ((id, place) in listOf(
                R.id.widget_time to plan.time, R.id.widget_date_text to plan.date, R.id.widget_temperature to plan.temperature,
                R.id.widget_condition to plan.condition, R.id.widget_range to plan.range,
            )) {
                val text = root.findViewById<TextView>(id)
                assertEquals("$kind $size", place != null, text.visibility == View.VISIBLE)
                if (place == null) continue
                var y = text.baseline
                var view: View = text
                while (view !== root) {
                    y += view.top
                    view = view.parent as View
                }
                assertEquals("$kind $size '${text.text}'", place.baseline, y / density, 0.7f)
            }
        }
    }

    @Test
    fun `the picture of the hours has exactly the size of its place, so nothing is scaled`() {
        for (context in listOf(widgetContext("zh"), widgetContext("en", 1.3f))) for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) {
            val image = showWidget(kind, size, context = context).visible().firstOrNull { it.id == R.id.widget_hours } as? ImageView ?: continue
            // One pixel can be lost when dp are rounded.
            assertTrue("$kind $size: width ${image.drawable.intrinsicWidth} in ${image.width}", abs(image.drawable.intrinsicWidth - image.width) <= 1)
            assertTrue("$kind $size: height ${image.drawable.intrinsicHeight} in ${image.height}", abs(image.drawable.intrinsicHeight - image.height) <= 1)
        }
    }

    @Test
    fun `all numbers have the units that the user has chosen`() {
        val root = showWidget(WidgetKind.Clock, fourByFour, context = widgetContext("en"), units = fahrenheit)
        assertEquals("48°", root.findViewById<TextView>(R.id.widget_temperature).text.toString())
        assertEquals("↑52° ↓37°", root.findViewById<TextView>(R.id.widget_range).text.toString())
        assertTrue(root.texts().map { it.text.toString() }.containsAll(listOf("Feels like 43°", "4 m/s")))
        assertEquals("Next 8 hours: 43 to 50 degrees, chance of rain up to 85% at 17:00", root.findViewById<View>(R.id.widget_hours).contentDescription)
        fun column(id: Int) = root.visible().filter { it.id == id }.map { (it as TextView).text.toString() }
        assertEquals(listOf("43°", "41°", "36°"), column(R.id.widget_day_low))
        assertEquals(listOf("52°", "50°", "46°"), column(R.id.widget_day_high))
    }

    /** As the launcher does it: Android itself chooses the one that fits best. */
    private fun RemoteViews.applyFor(size: SizeF, context: Context): View = ReflectionHelpers.callInstanceMethod(
        this, "apply", from(Context::class.java, context), from(ViewGroup::class.java, FrameLayout(context)),
        from(Class.forName("android.widget.RemoteViews${'$'}InteractionHandler"), null), from(SizeF::class.java, size),
    )

    @Test
    fun `the pictures for the list of widgets fit into the cells of the launcher`() {
        val context = widgetContext("en")
        for (kind in WidgetKind.entries) {
            val preview = WidgetViews(context, widgetPalettes(context, systemColors = false), fahrenheit, quality = 0.3f).preview(kind)
            for (size in WIDGET_SIZES.getValue(kind).filter { it.width >= 0.72f * kind.initial.width && it.height >= kind.initial.height }) {
                val view = preview.applyFor(size, context)
                view.measure(context, size)
                checkTexts("$kind $size", view)
            }
        }
    }

    @Test
    fun `the time has always 24 hours`() = everyWidget(listOf(widgetContext())) { name, root ->
        for (clock in root.visible().filterIsInstance<TextClock>().filter { it.id == R.id.widget_time }) {
            assertEquals(name, "HH:mm", clock.format24Hour)
            assertEquals(name, "HH:mm", clock.format12Hour)
        }
    }

    @Test
    fun `the date and the words follow the language of the app`() {
        fun texts(language: String) = showWidget(WidgetKind.Clock, fourByThree, context = widgetContext(language)).texts().map { it.text.toString() }
        // The phone speaks English in these tests. So the app writes the Chinese date itself.
        assertTrue(texts("zh").any { it.matches(Regex("""\d+月\d+日 周.""")) })
        assertTrue(texts("en").any { it.matches(Regex("""\w{3}, \w{3} \d+""")) })
        assertTrue(texts("zh").containsAll(listOf("多云", "15:30 开始下雨", "体感 6°", "日落 16:57")))
        assertTrue(texts("en").containsAll(listOf("Partly cloudy", "Rain from 15:30", "Feels like 6°")))
    }

    @Test
    fun `old data is grey, and very old data is not shown`() {
        fun text(state: WidgetState, id: Int) = showWidget(WidgetKind.Clock, fourByThree, sampleContent(state)).findViewById<TextView>(id)
        val palette = widgetPalettes(widgetContext(), systemColors = false).light
        assertEquals("9°" to palette.text, text(WidgetState.Fresh, R.id.widget_temperature).let { it.text.toString() to it.currentTextColor })
        assertEquals("9°" to palette.staleText, text(WidgetState.Stale, R.id.widget_temperature).let { it.text.toString() to it.currentTextColor })
        assertEquals("the time is never old", palette.text, text(WidgetState.Stale, R.id.widget_time).currentTextColor)
        assertEquals("--", text(WidgetState.Expired, R.id.widget_temperature).text.toString())
        assertEquals("点击刷新", text(WidgetState.Expired, R.id.widget_condition).text.toString())
        assertEquals(View.GONE, text(WidgetState.Loading, R.id.widget_temperature).visibility)

        val expired = showWidget(WidgetKind.Clock, fourByFour, sampleContent(WidgetState.Expired))
        for (id in listOf(R.id.widget_icon, R.id.widget_facts, R.id.widget_hours, R.id.widget_days, R.id.widget_line)) assertEquals(View.GONE, expired.findViewById<View>(id).visibility)
    }

    @Test
    fun `without weather, every size says what to do`() {
        for ((language, words) in listOf("zh" to "点击刷新", "en" to "Tap to refresh")) for (scale in listOf(1f, 1.15f, 1.3f, 2f)) {
            for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) {
                val texts = showWidget(kind, size, sampleContent(WidgetState.Expired), widgetContext(language, scale)).texts()
                val place = texts.singleOrNull { it.text.toString() == words }
                val name = "$kind $size $language $scale: ${texts.map { it.text }}"
                assertTrue(name, place != null)
                // Seen from a little further away, 9 dp are the least that can be read.
                assertTrue("$name ${place!!.textSize / 3}", place.textSize / 3 >= 9)
            }
        }
    }

    /** A line of text takes the room of the digits. In a very low widget, the digits matter more. */
    @Test
    fun `the digits are large in low widgets too`() {
        for (scale in listOf(1f, 1.3f, 2f)) for (height in 40..100 step 5) for (kind in WidgetKind.entries) {
            val plan = WidgetViews(widgetContext("en", scale), widgetPalettes(widgetContext(), systemColors = false)).plan(kind, SizeF(360f, height.toFloat()), sampleContent())
            for (place in listOfNotNull(plan.time, plan.temperature)) assertTrue("$kind $height $scale: ${place.size}", place.size >= 20)
        }
    }

    @Test
    fun `without the sky there is a plain surface in the colours of the system`() {
        val context = widgetContext()
        val root = showWidget(WidgetKind.Clock, fourByThree, systemColors = true)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_sky).visibility)
        assertEquals(context.getColor(android.R.color.system_neutral1_50), root.backgroundTintList!!.defaultColor)
        assertEquals(context.getColor(android.R.color.system_neutral1_900), root.findViewById<TextView>(R.id.widget_temperature).currentTextColor)
        assertEquals(View.VISIBLE, showWidget(WidgetKind.Clock, fourByThree).findViewById<View>(R.id.widget_sky).visibility)
    }

    @Test
    fun `the hours are times that never touch`() {
        for (language in listOf("zh", "en")) for (scale in listOf(1f, 1.3f, 2f)) for (width in 190..640 step 6) {
            val context = widgetContext(language, scale)
            // Every hour of the day can be the first one, also with midnight in the middle.
            for (later in 0L..23L step 5) {
                val content = sampleContent().run { copy(hours = hours.map { it.copy(hour = it.hour.copy(time = it.hour.time + Duration.ofHours(later))) }) }
                val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
                val plan = views.plan(WidgetKind.Clock, SizeF(width.toFloat(), 300f), content)
                val (geometry, texts) = views.hours(content, plan.hourCount, plan.hours!!)
                val name = "$language $scale $width +$later: ${texts.labels}"
                for ((labels, size) in listOf(texts.labels to geometry.labelSize, texts.numbers to geometry.numberSize)) {
                    fun half(i: Int) = Type.width(labels[i].orEmpty(), size, Type.MEDIUM) / 2
                    for (i in 1 until labels.size) assertTrue(name, geometry.columns[i] - half(i) - geometry.columns[i - 1] - half(i - 1) >= 3.9f)
                    assertTrue(name, geometry.columns.first() - half(0) >= -0.5f && geometry.columns.last() + half(labels.lastIndex) <= geometry.width + 0.5f)
                }
                assertEquals(name, if (language == "zh") "现在" else "Now", texts.labels.first())
                val time = Regex(if (language == "zh") """\d+时""" else """\d\d:00""")
                assertTrue(name, texts.labels.size in 3..12 && texts.labels.drop(1).all { it.matches(time) })
            }
        }
    }

    @Test
    fun `a day has its date, and a drop beside the chance of rain`() {
        fun names(language: String, size: SizeF, scale: Float = 1f): List<String> =
            showWidget(WidgetKind.Clock, size, context = widgetContext(language, scale)).visible().filter { it.id == R.id.widget_day_name }.map { (it as TextView).text.toString() }
        assertEquals(listOf("12月24日", "12月25日", "12月26日"), names("zh", fourByFour))
        assertEquals(listOf("Dec 24", "Dec 25", "Dec 26"), names("en", fourByFour))
        // Shorter where the bar of the temperatures would have no room.
        assertEquals(listOf("12/24", "12/25"), names("zh", SizeF(200f, 524f)).take(2))

        val content = sampleContent().run { copy(days = days.mapIndexed { i, day -> if (i == 1) day.copy(precipitationProbability = null) else day }) }
        val drops = showWidget(WidgetKind.Clock, fourByFour, content).visible().filter { it.id == R.id.widget_day_drop }
        assertEquals("no drop without a chance", 2, drops.size)
        for (drop in drops) assertTrue("${drop.width}", drop.width > 0)
    }

    @Test
    fun `a screen reader gets the weather, every fact, the hours and the days in words`() {
        fun spoken(language: String, weather: SampleWeather = SampleWeather.Showers) =
            showWidget(WidgetKind.Clock, fourByFour, sampleContent(weather = weather), widgetContext(language)).run {
                // Everything that has to be heard, from the top to the bottom. Large texts are part of the sentence about now.
                for (id in listOf(R.id.widget_icon, R.id.widget_condition, R.id.widget_range)) assertFalse(findViewById<View>(id).isImportantForAccessibility)
                visible().filter { it !is TextClock }.mapNotNull { it.contentDescription?.toString() }
            }
        assertEquals(
            listOf("现在：多云，9°，最高 11°，最低 3°", "15:30 开始下雨", "体感 6°", "风速 每小时14公里", "日落 16:57", "未来 8 小时：6 到 10 度，17 点降水概率最高 85%"),
            spoken("zh").take(6),
        )
        val english = spoken("en")
        assertEquals("Now: Partly cloudy, 9°, high 11°, low 3°", english.first())
        assertTrue("Next 8 hours: 6 to 10 degrees, chance of rain up to 85% at 17:00" in english)
        // The whole name of the day, not the short one that is drawn.
        assertEquals("Thursday, December 24: Light rain, chance of rain 70%, low 6°, high 11°", english[english.size - 3])
        assertTrue(spoken("en", SampleWeather.Snow).any { it == "Snow until 15:00" })
        val expired = showWidget(WidgetKind.Clock, fourByThree, sampleContent(WidgetState.Expired), widgetContext("en"))
        assertEquals("Tap to refresh", expired.findViewById<View>(R.id.widget_temperature).contentDescription)
    }

    /** Android refuses a widget whose pictures need more memory than 1.5 screens. `pictureBytes` decides how sharp they can be. */
    @Test
    fun `the memory of the pictures is known before they are drawn`() {
        val context = widgetContext("en")
        for (quality in listOf(1f, 0.5f)) for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) {
            val estimate = WidgetViews(context, widgetPalettes(context, systemColors = false), quality = quality).pictureBytes(kind, size, sampleContent())
            val pictures = showWidget(kind, size, context = context, quality = quality).visible().filterIsInstance<ImageView>().filter { it.drawable is BitmapDrawable }
            // The sky is there twice, for both themes.
            val real = pictures.sumOf { (if (it.id == R.id.widget_sky) 2L else 1L) * (it.drawable as BitmapDrawable).bitmap.allocationByteCount }
            assertTrue("$kind $size: $real, but $estimate were expected", real in estimate / 2..estimate)
        }
        // A large phone (1280 x 2800), with a 4x4 widget in both orientations. There is room for the sharpest pictures.
        val both = listOf(SizeF(309f, 555f), SizeF(640f, 300f)).sumOf { WidgetViews(context, widgetPalettes(context, false)).pictureBytes(WidgetKind.Clock, it, sampleContent()) }
        assertTrue("$both", both < 1280L * 2800 * 4)
    }

    @Test
    fun `both themes are in the same widget, with a darker sky in the dark one`() {
        fun brightness(isDark: Boolean): Double {
            val root = showWidget(WidgetKind.Clock, fourByThree, sampleContent(weather = SampleWeather.ClearDay), widgetContext(isDark = isDark))
            val sky = (root.findViewById<ImageView>(R.id.widget_sky).drawable as BitmapDrawable).bitmap
            return List(100) { ColorUtils.calculateLuminance(sky.getPixel(sky.width / 2, it * sky.height / 100)) }.average()
        }
        assertTrue(brightness(isDark = true) < 0.8 * brightness(isDark = false))
        assertNotEquals(brightness(isDark = true), brightness(isDark = false))
    }
}
