package io.github.handsomevictor.weather.widget

import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.domain.RainOutlook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class WidgetTextsTest {
    private fun texts(content: WidgetContent, language: String = "en", units: Units = Units()) =
        WidgetTexts(widgetContext(language).resources, Locale.forLanguageTag(language), content, units)

    private fun facts(weather: SampleWeather, language: String = "en") = texts(sampleContent(weather = weather), language).facts.map { it.text }

    @Test
    fun `rain comes first, then what one feels, then the wind`() {
        assertEquals(listOf("15:30 开始下雨", "体感 6°", "14 km/h", "日落 16:57", "湿度 82%", "紫外线 1"), facts(SampleWeather.Showers, "zh"))
        assertEquals(listOf("Rain until 17:00", "Feels like 3°"), facts(SampleWeather.Rain).take(2))
        assertEquals(listOf("雪约 15:00 停", "体感 -4°"), facts(SampleWeather.Snow, "zh").take(2))
        assertEquals("Rain for hours", facts(SampleWeather.Storm).first())
        // A strong sun is more important than the time when it sets.
        assertEquals(listOf("No rain for 8 h", "Feels like 14°", "9 km/h", "UV 6", "Sunset 16:57", "Humidity 82%"), facts(SampleWeather.ClearDay))
    }

    @Test
    fun `in the night there is no UV index, and the next sunrise is the one of tomorrow`() =
        assertEquals(listOf("No rain for 8 h", "Feels like -5°", "4 km/h", "Sunrise 08:42", "Humidity 82%"), facts(SampleWeather.ClearNight))

    @Test
    fun `a sunset at eight in the morning is left out`() {
        val content = sampleContent(weather = SampleWeather.ClearDay)
        assertTrue("Sunset 16:57" in texts(content).facts.map { it.text })
        assertEquals(texts(content).facts.filterNot { it.text.startsWith("Sunset") }, texts(content.copy(isElsewhere = true)).facts)
    }

    @Test
    fun `every sentence about rain has a short form`() {
        val now = sampleContent().now
        fun rain(rain: RainOutlook, isSnow: Boolean = false) = texts(sampleContent().copy(rain = rain, isSnow = isSnow)).facts.first()
        assertEquals("It is raining", rain(RainOutlook.Raining(null)).text)
        assertEquals("It is snowing", rain(RainOutlook.Raining(null), isSnow = true).text)
        assertEquals("Showers from 15:05", rain(RainOutlook.OnAndOff(now + Duration.ofHours(2), now + Duration.ofHours(5))).text)
        assertEquals("Snow from 14:05", rain(RainOutlook.Starts(now + Duration.ofHours(1), null), isSnow = true).text)
        assertEquals("Chance of rain 45%", rain(RainOutlook.Possible(45)).text)
        assertEquals(R.drawable.ic_drop_small to true, rain(RainOutlook.Possible(45)).run { icon to isRain })
        // It must not say that it is dry while the weather is called rain.
        assertEquals("Hardly any rain", rain(RainOutlook.AlmostDry).text)
        assertEquals("Hardly any snow", rain(RainOutlook.AlmostDry, isSnow = true).text)
        // Nobody knows when. But the hours below it know how likely it is.
        assertEquals("Chance of rain 85%", rain(RainOutlook.Unknown).text)
        // An empty drop, not a blue one: this is no rain.
        for (outlook in listOf(RainOutlook.AlmostDry, RainOutlook.Dry)) {
            val fact = texts(sampleContent(weather = SampleWeather.ClearDay).copy(rain = outlook)).facts.first()
            assertEquals(R.drawable.ic_drop_empty_small to false, fact.icon to fact.isRain)
        }
    }

    @Test
    fun `the longest sentences about rain have an even shorter form, and a screen reader still says all of it`() {
        val now = sampleContent().now
        fun rain(rain: RainOutlook, language: String = "en", isSnow: Boolean = false, canSnow: Boolean = false): Pair<String, String> {
            val content = sampleContent().run { copy(rain = rain, isSnow = isSnow, hours = hours.map { it.copy(hour = it.hour.copy(canSnow = canSnow)) }) }
            return texts(content, language).facts.first().shorter().run { text to spoken }
        }
        val showers = RainOutlook.OnAndOff(now + Duration.ofHours(2), now + Duration.ofHours(5))
        assertEquals("Rain 45%" to "Chance of rain 45%", rain(RainOutlook.Possible(45)))
        assertEquals("45%" to "Chance of rain or snow 45%", rain(RainOutlook.Possible(45), canSnow = true))
        assertEquals("降水 45%" to "降水概率 45%", rain(RainOutlook.Possible(45), "zh"))
        assertEquals("Rain from 15:05" to "Showers from 15:05", rain(showers))
        assertEquals("Snow from 15:05" to "Snow showers from 15:05", rain(showers, isSnow = true))
        assertEquals("the others are short already", "Hardly any rain" to "Hardly any rain", rain(RainOutlook.AlmostDry))
    }

    /** The widget is there to know it without opening the app. So "it stays dry" is an answer too. */
    @Test
    fun `there is always something about rain`() {
        for (language in listOf("zh", "en")) for (weather in SampleWeather.entries) for (rain in SampleWeather.entries.map { it.rain } + listOf(RainOutlook.AlmostDry, RainOutlook.Unknown, RainOutlook.Possible(40))) {
            val fact = texts(sampleContent(weather = weather).copy(rain = rain), language).facts.first()
            assertTrue("$weather $rain: $fact", fact.isImportant && fact.icon in setOf(R.drawable.ic_drop_small, R.drawable.ic_drop_empty_small, R.drawable.ic_snow_small))
        }
        val unknown = sampleContent().run { copy(rain = RainOutlook.Unknown, hours = hours.map { it.copy(hour = it.hour.copy(probability = null)) }) }
        assertEquals("nobody knows anything", "Feels like 6°", texts(unknown).facts.first().text)
    }

    @Test
    fun `the facts that matter come before all others`() {
        for (weather in SampleWeather.entries) {
            val facts = texts(sampleContent(weather = weather)).facts
            assertEquals("$weather", listOf(true, true, true), facts.take(3).map { it.isImportant })
            assertTrue("$weather", facts.drop(3).none { it.isImportant })
        }
    }

    @Test
    fun `it does not promise a dry day above bars with a chance of rain`() {
        val clear = sampleContent(weather = SampleWeather.ClearDay)
        fun rain(probability: Int) = texts(clear.copy(hours = clear.hours.map { it.copy(hour = it.hour.copy(probability = probability)) })).facts.first().text
        assertEquals(listOf("No rain for 8 h", "No rain for 8 h", "Chance of rain 20%"), listOf(0, 19, 20).map(::rain))
    }

    @Test
    fun `everything says what it is`() {
        for (language in listOf("zh", "en")) for (weather in SampleWeather.entries) for (fact in texts(sampleContent(weather = weather), language).facts) {
            assertTrue("$fact", fact.icon != null || fact.text.any { it.isLetter() })
        }
        val wind = texts(sampleContent(), units = Units(wind = WindUnit.MetersPerSecond)).facts.single { it.icon == R.drawable.ic_wind_small }
        assertEquals("4 m/s", wind.text)
        assertEquals("wind 4 meters per second", wind.spoken)
    }

    @Test
    fun `what is not known is left out`() {
        val little = WidgetContent(WidgetState.Fresh, sampleContent().now, sampleContent().zone, temperature = 4.0)
        texts(little).run {
            assertEquals("4°", temperature)
            assertNull(condition)
            assertNull(range)
            assertEquals(emptyList<Fact>(), facts)
            assertEquals("Now: 4°", spoken)
        }
    }
}
