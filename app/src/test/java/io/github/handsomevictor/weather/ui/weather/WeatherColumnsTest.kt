package io.github.handsomevictor.weather.ui.weather

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.theme.AppTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The texts of the chart and of the days, measured with the fonts of Android: in both languages, on every width from the smallest phone
 * to a large one, and with small and large letters.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxhdpi")
class WeatherColumnsTest {
    private val morning = Instant.parse("2026-12-23T07:17:00Z")
    private val real = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), morning)

    private class Look(val context: Context, val scale: Float, val width: Int) {
        val density = Density(3f, scale)
        val fonts = createFontFamilyResolver(context)
        override fun toString() = "${context.resources.configuration.locales[0]}, $scale, $width dp"
    }

    private val looks = listOf("zh-CN", "en-US").flatMap { language ->
        val app = ApplicationProvider.getApplicationContext<Context>()
        val context = app.createConfigurationContext(
            Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) },
        )
        listOf(1f, 1.3f, 2f).flatMap { scale -> listOf(320, 360, 393, 411, 450).map { Look(context, scale, it) } }
    }

    private fun Look.page(forecast: Forecast = real, now: Instant = morning, units: Units = Units()) =
        weatherPage(PlaceWeather(forecast, null), now, units, context.resources)!!

    private fun Look.chart(card: HoursCard) = ChartPicture(
        card, visibleWidth = width - 32f, density, TextMeasurer(fonts, density, LayoutDirection.Ltr, cacheSize = 0), AppTypography.labelSmall,
    )

    @Test
    fun `texts in the chart never touch, whatever the time of the day`() {
        for (look in looks) for (hours in 0L..23L) {
            val card = look.page(now = morning + Duration.ofHours(hours)).hours!!
            val chart = look.chart(card)
            val where = "$look, ${card.labels[1].text}"
            fun width(pixels: Int) = pixels / look.density.density
            val labels = chart.labelStarts.mapIndexedNotNull { i, start -> start?.let { Triple(card.labels[i].text, it, it + width(chart.labels[i].size.width)) } }
            for ((a, b) in labels.zipWithNext()) assertTrue("$where: $a and $b", b.second - a.third >= 4)
            // 10 dp are between the chart and the edge of its card.
            assertTrue("$where: $labels", labels.first().second > -9 && labels.last().third < chart.geometry.width + 9)
            for ((i, label) in card.labels.withIndex()) if (i == 0 || label.startsDay) assertNotNull("$where: ${label.text}", chart.labelStarts[i])
            // Only the hours right next to a date make room for it. The last one of all has no room at its right with the largest letters.
            for (i in card.labels.indices) if (chart.labelStarts[i] == null && !(look.scale == 2f && i == card.labels.lastIndex)) {
                assertTrue("$where: ${card.labels[i].text}", listOf(i - 1, i + 1).any { card.labels.getOrNull(it)?.startsDay == true })
            }
            val slots = chart.geometry.slots
            for (numbers in listOf(chart.numbers, chart.barNumbers)) for (i in 1 until numbers.size) {
                val (a, b) = (numbers[i - 1] ?: continue) to (numbers[i] ?: continue)
                assertTrue("$where: number $i", slots[i].x - slots[i - 1].x - width(a.size.width + b.size.width) / 2 >= 4)
            }
        }
    }

    @Test
    fun `with normal letters 8 hours are on the screen, also at midnight`() {
        for (look in looks.filter { it.scale == 1f }) for (hours in 0L..23L) {
            val card = look.page(now = morning + Duration.ofHours(hours)).hours!!
            // One less on the smallest phone, where "14:00" is wider than an eighth of the card.
            assertTrue("$look", look.hoursOnScreen(card) >= (if (look.width < 360) 6.99f else 7.99f))
        }
    }

    /** From "Now" to the one that is cut in half by the edge of the card. */
    private fun Look.hoursOnScreen(card: HoursCard): Float = chart(card).geometry.slots.let { (width - 32 - 26) / (it[1].x - it[0].x) }

    @Test
    fun `the edge of the card always cuts an hour in half, so that everybody sees that there is more`() {
        for (look in looks) for (hours in 0L..23L) {
            val onScreen = look.hoursOnScreen(look.page(now = morning + Duration.ofHours(hours)).hours!!)
            assertEquals("$look", onScreen.roundToInt().toFloat(), onScreen, 0.01f)
            assertTrue("$look: $onScreen", onScreen > 3)
        }
    }

    private fun Look.columns(card: DaysCard): Pair<DayColumns, ColumnNames> {
        fun text(id: Int) = context.getString(id)
        val names = ColumnNames(text(R.string.days_date), text(R.string.days_weather), card.chanceName, text(R.string.days_low), text(R.string.days_high))
        return DayColumns(card.days, names, AppTypography.bodyMedium, AppTypography.labelSmall, density, fonts) to names
    }

    @Test
    fun `the columns of the days never touch, and every text fits into its own`() {
        // Long names, and three digits.
        val warm = real.copy(days = real.days.mapIndexed { i, day ->
            if (i % 5 == 3) day.copy(weatherCode = 99, precipitationProbability = 100, maxTemperature = 41.0, minTemperature = -24.0) else day
        })
        for (look in looks) for (units in listOf(Units(), Units(TemperatureUnit.Fahrenheit))) for (forecast in listOf(real, warm)) {
            val card = look.page(forecast, units = units).days!!
            val (columns, names) = look.columns(card)
            val measurer = TextMeasurer(look.fonts, look.density, LayoutDirection.Ltr, cacheSize = 0)
            fun width(text: String, weight: FontWeight = FontWeight.Normal) =
                measurer.measure(AnnotatedString(text), AppTypography.bodyMedium.copy(fontWeight = weight)).size.width
            // The room inside of the card.
            val width = ((look.width - 32 - 28) * look.density.density).toInt()
            val places = columns.placesIn(width)
            val order = listOfNotNull(places.name, places.weather?.condition, places.weather?.chance, places.low, places.bar, places.high)
            for ((a, b) in order.zipWithNext()) assertTrue("$look: $a and $b", b.left - a.right >= 8 * look.density.density - 1)
            assertEquals("$look", width, places.high.right)
            assertTrue("$look: the bar has ${places.bar.width}", places.bar.width >= (if (places.weather == null) 0 else 44 * 3 - 1))
            for (day in card.days) {
                assertTrue("$look: ${day.name}", width(day.name, FontWeight.Medium) <= places.name.width)
                assertTrue("$look: ${day.low}", width(day.low) <= places.low.width)
                assertTrue("$look: ${day.high}", width(day.high, FontWeight.Medium) <= places.high.width)
                val weather = places.weather ?: continue
                for (word in day.condition.split(' ')) assertTrue("$look: $word", width(word) <= weather.condition.width)
                // With the drop in front of it.
                val chance = day.chance ?: continue
                assertTrue("$look: $chance", width(chance) + (10 * look.scale + 2) * 3 <= weather.chance.width + 1)
            }
            assertTrue(names.chance.isNotEmpty())
        }
    }

    @Test
    fun `the columns stand side by side on a normal phone, and the words are there when they do not`() {
        val wide = looks.filter { look -> look.columns(look.page().days!!).first.placesIn(((look.width - 60) * 3)).weather != null }
        assertTrue(wide.toString(), looks.filter { it.scale == 1f && it.width >= 360 }.all { it in wide })
        assertTrue("$wide", looks.filter { it.scale == 2f }.none { it in wide })
        assertEquals("小雨 · 降水概率 47%", looks.first().page().days!!.days[7].conditionAndChance)
        assertEquals("Light rain · Chance of rain 47%", looks.last().page().days!!.days[7].conditionAndChance)
    }

    /** "Chance of rain 90%" next to "Snow" would be wrong. */
    @Test
    fun `where it can snow the words say so`() {
        val look = looks.last()
        val snow = real.copy(
            hours = real.hours.map { it.copy(weatherCode = 73) },
            days = real.days.mapIndexed { i, day -> if (i == 2) day.copy(weatherCode = 73, precipitationProbability = 90) else day },
        )
        val page = look.page(snow)
        assertEquals("Snow · Chance of rain or snow 90%", page.days!!.days[1].conditionAndChance)
        assertTrue(page.days.days[1].description, ": Snow, chance of rain or snow 90%, " in page.days.days[1].description)
        assertEquals("Chance of rain or snow" to "Chance of rain or snow", page.days.chanceName to page.hours!!.barName)
        assertTrue(page.hours.description, "chance of rain or snow up to" in page.hours.description!!)
        val mild = look.page(real.copy(days = real.days.map { it.copy(weatherCode = 61, minTemperature = it.maxTemperature) }))
        assertEquals("Chance of rain" to "Chance of rain", mild.days!!.chanceName to mild.hours!!.barName)
    }
}
