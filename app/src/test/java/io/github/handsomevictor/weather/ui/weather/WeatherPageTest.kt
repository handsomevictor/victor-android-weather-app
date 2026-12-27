package io.github.handsomevictor.weather.ui.weather

import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.StationObservation
import io.github.handsomevictor.weather.domain.chooseCurrentWeather
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.components.describe
import io.github.handsomevictor.weather.widget.WidgetContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** What the page says about a real answer of the forecast API, from a quarter past eight in the morning. */
@RunWith(RobolectricTestRunner::class)
class WeatherPageTest {
    private val now = Instant.parse("2026-12-23T07:17:00Z")
    private val resources get() = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private val real = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)

    private fun page(
        forecast: Forecast = real, now: Instant = this.now, units: Units = Units(), current: CurrentWeather? = forecast.current?.let { CurrentWeather(it, null) },
    ) = weatherPage(PlaceWeather(forecast, current), now, units, resources)

    private fun WeatherPage.metric(label: Int) = metrics.firstOrNull { it.label == label }?.value

    @Test
    fun `the large texts`() {
        val page = page()!!
        assertEquals("7°", page.temperature)
        assertEquals("Overcast · High 10°, low 6°", page.summary)
        assertEquals("Feels like 4° · 1° colder than yesterday", page.comparison)
        assertNull(page.station)
    }

    @Test
    @Config(qualifiers = "zh")
    fun `the same in Chinese`() {
        val page = page()!!
        assertEquals("阴 · 最高 10° 最低 6°", page.summary)
        assertEquals("体感 4° · 比昨天低 1°", page.comparison)
        assertEquals("8 km/h 西南", page.metric(R.string.metric_wind))
        assertEquals(listOf("今天", "12月24日", "12月25日"), page.days!!.days.take(3).map { it.name })
        assertEquals("16 天预报 · 第 8 天以后只是趋势", page.days.title)
        assertEquals("未来 8 小时不会下雨", page.hours!!.rain!!.text)
        val paris = ZoneId.of("Europe/Paris")
        assertEquals("昨天 22:17", clockTime(now - Duration.ofHours(10), paris, now.atZone(paris), resources))
    }

    /** The amounts of this forecast are zero, but the weather of now has a name of its own. */
    @Test
    fun `the sentence about rain does not deny the weather at the top`() {
        fun with(code: Int) = page(current = CurrentWeather(real.current!!.copy(weatherCode = code), null))!!
        val rain = with(61)
        assertEquals("Light rain · High 10°, low 6°", rain.summary)
        assertEquals("Almost no rain in the next 8 hours", rain.hours!!.rain!!.text)
        assertFalse(rain.hours.rain.isWet)
        val snow = with(71).hours!!.rain!!
        assertEquals("Almost no snow in the next 8 hours", snow.text)
        assertEquals(R.drawable.ic_weather_snow, snow.icon)
        assertEquals("No rain in the next 8 hours", page()!!.hours!!.rain!!.text)
    }

    @Test
    fun `48 hours from now on`() {
        val hours = page()!!.hours!!
        assertEquals(48, hours.hours.size)
        assertEquals(listOf("Now", "09:00", "10:00"), hours.labels.take(3).map { it.text })
        // The chart starts with the large number.
        assertEquals("7°", hours.numbers.first())
        // At midnight the date stands there.
        assertEquals(listOf("Dec 24", "Dec 25"), hours.labels.filter { it.startsDay }.map { it.text })
        val soon = "Next 8 hours: 7 to 10 degrees, chance of rain up to 8% at 10:00"
        assertEquals("$soon. Then until Friday, December 25 at 07:00: 7 to 11 degrees, chance of rain 0%", hours.description)
        assertFalse(hours.rain!!.isWet)
    }

    @Test
    fun `the sentence, the chart and the widget name the same number`() {
        // The last hour of the chart begins at 15:00 in Paris. The one after it has the highest number.
        val probabilities = mapOf(Instant.parse("2026-12-23T14:00:00Z") to 44, Instant.parse("2026-12-23T15:00:00Z") to 70)
        val dry = real.copy(
            hours = real.hours.map { it.copy(precipitation = 0.0, precipitationProbability = probabilities[it.time] ?: 5) },
            quarterHours = real.quarterHours.map { it.copy(precipitation = 0.0) },
        )
        val card = page(dry)!!.hours!!
        assertEquals("Rain is possible in the next 8 hours, chance up to 44%", card.rain!!.text)
        val soon = "Next 8 hours: 7 to 10 degrees, chance of rain up to 44% at 15:00"
        assertEquals("$soon. Then until Friday, December 25 at 07:00: 7 to 11 degrees, chance of rain up to 70%, Wednesday, December 23 at 16:00", card.description)
        val widget = WidgetContent.of(PlaceWeather(dry, CurrentWeather(dry.current!!, null)), tried = true, now, dry.zone)
        assertEquals(soon, resources.describe(widget.hours.take(8).map { it.hour }, widget.zone))
    }

    @Test
    fun `yesterday is not in the list, and day 8 is the first one of the trend`() {
        val days = page()!!.days!!.days
        assertEquals("Today", days.first().name)
        assertEquals(List(7) { false } + List(days.size - 7) { true }, days.map { it.isTrend })
        assertEquals(listOf("Dec 24", "Dec 25", "Dec 26"), days.subList(1, 4).map { it.name })
        assertEquals("Jan 7", days.last().name)
        assertEquals("Trend, Wednesday, December 30: Light rain, chance of rain 47%, low 4°, high 10°", days[7].description)
        assertTrue(days.all { it.from!! in 0f..1f && it.to!! in it.from!!..1f })
        // The last days have no probability.
        assertEquals(listOf("Overcast", null, "Overcast"), days.last().run { listOf(condition, chance, conditionAndChance) })
        assertEquals(listOf("Light rain", "47%", "Light rain · Chance of rain 47%"), days[7].run { listOf(condition, chance, conditionAndChance) })
    }

    @Test
    fun `a day without data shows no numbers`() {
        val days = real.days.toMutableList().apply {
            this[3] = this[3].copy(minTemperature = null, maxTemperature = null, weatherCode = null, precipitationProbability = null)
            this[4] = this[4].copy(minTemperature = null, weatherCode = null)
        }
        val rows = page(real.copy(days = days))!!.days!!.days
        assertEquals(listOf("–", null, "–", "–", "–", null, null), rows[2].run { listOf(condition, chance, conditionAndChance, low, high, from, to) })
        assertEquals(listOf("–", "23%", "Chance of rain 23%", "–", "10°", null, null), rows[3].run { listOf(condition, chance, conditionAndChance, low, high, from, to) })
        assertTrue(rows[3].description, rows[3].description.endsWith(": chance of rain 23%, low –, high 10°"))
    }

    @Test
    fun `the metrics`() {
        val page = page()!!
        assertEquals("8 km/h SW", page.metric(R.string.metric_wind))
        assertEquals("82%", page.metric(R.string.metric_humidity))
        assertEquals("08:42 / 16:57", page.metric(R.string.metric_sun))
        assertEquals("1 low", page.metric(R.string.metric_uv))
        assertEquals("1024 hPa", page.metric(R.string.metric_pressure))
        assertEquals("36 km", page.metric(R.string.metric_visibility))
    }

    @Test
    fun `wind, visibility and sun at their limits`() {
        fun wind(speed: Double, direction: Int?) =
            page(current = CurrentWeather(real.current!!.copy(windSpeed = speed, windDirection = direction), null))!!.metric(R.string.metric_wind)
        assertEquals("10 km/h N", wind(10.0, 338))
        assertEquals("10 km/h N", wind(10.0, 360))
        assertEquals("10 km/h NW", wind(10.0, 337))
        assertEquals("0 km/h", wind(0.2, 90))
        assertEquals("10 km/h", wind(10.0, null))
        fun visibility(meters: Double) = page(real.copy(hours = real.hours.map { it.copy(visibility = meters) }))!!.metric(R.string.metric_visibility)
        assertEquals("350 m", visibility(360.0))
        assertEquals("1 km", visibility(1_000.0))
        fun sun(up: Boolean) = page(real.copy(days = real.days.map { it.copy(sunrise = null, sunset = null, sunIsUpAllDay = up) }))!!.metric(R.string.metric_sun)
        assertEquals("Sun is up all day", sun(up = true))
        assertEquals("Sun stays down", sun(up = false))
        assertEquals(
            listOf(R.string.uv_low, R.string.uv_moderate, R.string.uv_high, R.string.uv_very_high, R.string.uv_extreme),
            listOf(2.4, 5.0, 6.0, 10.4, 11.0).map(::uvLevel),
        )
    }

    @Test
    fun `other units`() {
        val page = page(units = Units(TemperatureUnit.Fahrenheit, WindUnit.MetersPerSecond))!!
        assertEquals("44°", page.temperature)
        assertEquals("Overcast · High 50°, low 43°", page.summary)
        // 1.3 degrees Celsius are 2.4 degrees Fahrenheit, without the 32.
        assertEquals("Feels like 39° · 2° colder than yesterday", page.comparison)
        assertEquals("2 m/s SW", page.metric(R.string.metric_wind))
    }

    @Test
    fun `old data shows what the forecast said for now and hides the values that are too old`() {
        val page = page(now = now + Duration.ofHours(30))!!
        assertEquals("Today", page.days!!.days.first().name)
        assertEquals(real.days[2].date, page.days.days.first().date)
        assertNotNull(page.comparison)
        assertFalse(page.comparison!!.contains("Feels like"))
        assertNull(page.metric(R.string.metric_wind))
        assertNotNull(page.metric(R.string.metric_sun))
        assertNull(page(now = now + Duration.ofDays(20)))
    }

    @Test
    fun `the small answer for widgets is enough for a page`() {
        val page = page(parseForecast(testJson, fixture("openmeteo/forecast_widget.json"), now))
        assertNotNull(page?.hours)
        assertNull(page!!.comparison)
        assertEquals("4-day forecast", page.days?.title)
    }

    @Test
    fun `a station is named with its distance`() {
        val station = StationObservation("1", "Montsouris", 3.24, now - Duration.ofMinutes(5), temperature = 5.0)
        val page = page(current = chooseCurrentWeather(real.current, station, now))!!
        assertEquals("5°", page.temperature)
        assertEquals("Measured at Montsouris, 3.2 km away", page.station)
    }

    @Test
    fun `the time of the update has its day when it was not today`() {
        val paris = ZoneId.of("Europe/Paris")
        fun text(hours: Long) = clockTime(now - Duration.ofHours(hours), paris, now.atZone(paris), resources)
        assertEquals("08:17", text(0))
        assertEquals("yesterday 22:17", text(10))
        assertEquals("Dec 20 08:17", text(72))
        assertEquals("Dec 13", text(240))
    }
}
