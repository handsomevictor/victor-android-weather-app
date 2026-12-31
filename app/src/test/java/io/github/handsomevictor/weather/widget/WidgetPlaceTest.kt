package io.github.handsomevictor.weather.widget

import android.util.SizeF
import android.view.View
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.HoursGeometry
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The name of the place. [WidgetViewsTest] checks a short one in every size and state. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxhdpi")
class WidgetPlaceTest {
    private val names = listOf("zh" to "巴黎", "zh" to "布洛涅-比扬古", "en" to "Paris", "en" to "Boulogne-Billancourt")

    @Test
    fun `a long name is not cut off either and touches nothing`() {
        for ((language, name) in names.filter { it.second.length > 5 }) for (scale in listOf(1f, 1.3f)) {
            val context = widgetContext(language, scale)
            for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) for (weather in listOf(SampleWeather.Showers, SampleWeather.Storm, SampleWeather.ClearNight)) {
                checkTexts("$name $scale $kind $size $weather", showWidget(kind, size, sampleContent(weather = weather, place = name), context, quality = 0.2f))
            }
        }
    }

    @Test
    fun `nothing that matters goes away for the name`() {
        for ((language, name) in names) for (scale in listOf(1f, 1.3f)) {
            val context = widgetContext(language, scale)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            for ((kind, sizes) in WIDGET_SIZES) for (size in sizes) for (weather in SampleWeather.entries) {
                fun shown(place: String?): Pair<Set<String>, List<Int>> {
                    val content = sampleContent(weather = weather, place = place)
                    val texts = views.texts(content)
                    val plan = views.plan(kind, size, content, texts)
                    val row = plan.facts?.facts.orEmpty().map { fact -> texts.facts.find { fact == it.shorter() } ?: fact }
                    val parts = mapOf(
                        "time" to (plan.time != null), "date" to (plan.date != null),
                        "condition" to (plan.condition != null || row.any { it.text.endsWith(texts.condition!!) }),
                        "range" to (plan.range != null || row.any { it.text == texts.range }), "rain" to (texts.facts[0] in row),
                        "feels like" to (texts.facts[1] in row), "wind" to (texts.facts[2] in row),
                        "chances" to (plan.hours != null && plan.hours.height + 0.01f >= HoursGeometry.heightWithChances(scale)),
                    )
                    return parts.filterValues { it }.keys to listOf(plan.hourCount, plan.days?.count ?: 0)
                }
                val (without, with) = shown(null) to shown(name)
                val where = "$name $scale $kind $size $weather"
                assertEquals(where, emptySet<String>(), without.first - with.first)
                assertTrue("$where: ${without.second}, then ${with.second}", with.second.zip(without.second).all { (now, before) -> now >= before })
            }
        }
    }

    @Test
    fun `the usual sizes show a short name in any weather`() {
        for ((language, name) in listOf("zh" to "巴黎", "en" to "Paris")) for (weather in SampleWeather.entries) for ((width, height) in listOf(
            360f to 300f, 360f to 196f, 360f to 404f, 309f to 270f, 309f to 555f, 368f to 343f, 640f to 300f,
        )) {
            val root = showWidget(WidgetKind.Clock, SizeF(width, height), sampleContent(weather = weather, place = name), widgetContext(language), quality = 0.2f)
            assertTrue("$language $weather $width x $height", root.texts().any { it.id == R.id.widget_place && it.text.startsWith(name) })
        }
    }

    private fun WidgetPlan.has(name: String) = place != null || facts?.facts.orEmpty().any { it.text == name }

    /** Launchers have cells of many sizes, so there is no list of all of them. */
    @Test
    fun `from two rows on, every size shows a short name in any weather, and the rest is still there`() {
        fun plans(name: String, language: String, widths: IntProgression, heights: IntProgression, check: (String, SampleWeather, SizeF, WidgetPlan, WidgetPlan) -> Unit) {
            val context = widgetContext(language)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            for (weather in SampleWeather.entries) for (width in widths) for (height in heights) {
                val size = SizeF(width.toFloat(), height.toFloat())
                fun plan(place: String?) = views.plan(WidgetKind.Clock, size, sampleContent(weather = weather, place = place))
                check("$name $weather $width x $height", weather, size, plan(name), plan(null))
            }
        }
        for ((language, name) in listOf("zh" to "巴黎", "en" to "Paris", "en" to "Naples")) {
            plans(name, language, 280..412 step 22, 190..590 step 16) { where, _, _, with, without ->
                assertTrue(where, with.has(name))
                assertTrue("$where: days", (with.days?.count ?: 0) >= (without.days?.count ?: 0))
                assertTrue("$where: hours", with.hourCount >= without.hourCount)
                assertTrue("$where: digits", with.temperature.size >= 0.85f * without.temperature.size)
            }
        }
    }

    /** On a phone that is 360 dp wide, two rows of a launcher are 327 x 172 or 259 x 173. Cold weather has the longest numbers. */
    @Test
    fun `also the lowest widgets with two rows show the name in every weather, and nothing goes away for it`() {
        val showers = sampleContent()
        for ((language, name) in listOf("zh" to "巴黎", "zh" to "巴黎附近", "en" to "London", "en" to "Near Paris")) {
            val context = widgetContext(language)
            val views = WidgetViews(context, widgetPalettes(context, systemColors = false))
            for (condition in WeatherCondition.entries) for (change in listOf(0.0, -22.0)) for ((width, height) in listOf(240 to 173, 259 to 173, 283 to 172, 283 to 196, 327 to 160, 327 to 172)) {
                val content = showers.copy(
                    condition = condition, isSnow = condition.isSnow, windSpeed = 105.0, temperature = showers.temperature!! + change, feelsLike = showers.feelsLike!! + change,
                    rain = if (condition.isWet) showers.rain else RainOutlook.Dry,
                    today = showers.today?.run { copy(maxTemperature = maxTemperature!! + change, minTemperature = minTemperature!! + change) },
                    hours = showers.hours.map { it.copy(hour = it.hour.copy(temperature = it.hour.temperature!! + change)) },
                )
                val size = SizeF(width.toFloat(), height.toFloat())
                fun important(plan: WidgetPlan) = plan.facts?.facts.orEmpty().count { it.isImportant }
                val with = views.plan(WidgetKind.Clock, size, content.copy(place = name))
                val without = views.plan(WidgetKind.Clock, size, content.copy(place = null))
                val where = "$name $condition ${content.temperature} $size"
                assertTrue(where, with.has(name))
                assertTrue("$where: facts", important(with) >= important(without) && with.condition != null && with.date != null)
                assertTrue("$where: hours", with.hourCount >= without.hourCount && with.hours!!.height >= HoursGeometry.heightWithChances(1f) - 0.01f)
                assertTrue("$where: digits", with.temperature.size >= 0.85f * without.temperature.size)
            }
        }
        for (weather in listOf(SampleWeather.Storm, SampleWeather.Snow, SampleWeather.ClearNight)) for ((width, height) in listOf(259f to 173f, 327f to 172f)) for ((language, name) in listOf("en" to "London", "zh" to "巴黎附近")) {
            val root = showWidget(WidgetKind.Clock, SizeF(width, height), sampleContent(weather = weather, place = name), widgetContext(language), quality = 0.2f)
            checkTexts("$name $weather $width x $height", root)
        }
    }

    @Test
    fun `of a long name without room there is the beginning, and a screen reader says all of it`() {
        val long = "Boulogne-Billancourt"
        val context = widgetContext("en")
        val found = SampleWeather.entries.flatMap { weather ->
            listOf(WidgetKind.Clock to (360f to 196f), WidgetKind.Clock to (309f to 127f), WidgetKind.Square to (172f to 196f), WidgetKind.Square to (210f to 377f)).map { (kind, size) ->
                val (width, height) = size
                val root = showWidget(kind, SizeF(width, height), sampleContent(weather = weather, place = long), context, quality = 0.2f)
                root.texts().firstOrNull { it.text.startsWith("Boul") }?.also { text ->
                    assertTrue(root.findViewById<View>(R.id.widget_temperature).contentDescription.contains(long))
                    val shown = text.text.toString().removeSuffix(" ·")
                    assertTrue(shown, shown == long || shown.endsWith("…") && shown.length >= 6)
                }?.text?.toString()
            }
        }.filterNotNull()
        assertTrue("$found", "Boulogne…" in found && "Boulogne-Billancourt" in found && found.size >= 34)
    }

    @Test
    fun `a name is only made shorter as long as people know the place`() {
        assertEquals(listOf("Versaill…", "Versail…", "Versai…", "Versa…"), shortened("Versailles"))
        assertEquals(listOf("San Francis…", "San Franci…", "San Franc…", "San Fran…", "San Fra…"), shortened("San Francisco"))
        assertEquals("Near Ver…", shortened("Near Versailles").last())
        assertEquals("Saint-Ger…", shortened("Saint-Germain-en-Laye").last())
        assertEquals("Boulo…", shortened("Boulogne-Billancourt").last())
        assertTrue("Boulogne…" in shortened("Boulogne-Billancourt"))
        assertEquals(listOf("凡尔赛…"), shortened("凡尔赛附近"))
        for (short in listOf("Paris", "New York", "巴黎", "那不勒斯", "巴黎附近", "")) assertEquals(short, emptyList<String>(), shortened(short))
    }

    @Test
    fun `without a name, and without weather, there is nothing`() {
        val size = SizeF(360f, 300f)
        for (content in listOf(sampleContent(place = null), sampleContent(WidgetState.Loading), sampleContent(WidgetState.Expired))) {
            assertEquals(View.GONE, showWidget(WidgetKind.Clock, size, content).findViewById<View>(R.id.widget_place).visibility)
        }
    }
}
