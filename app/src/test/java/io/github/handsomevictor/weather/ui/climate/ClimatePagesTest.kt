package io.github.handsomevictor.weather.ui.climate

import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** What the climate pages say about days whose statistics are easy to calculate by hand. */
@RunWith(RobolectricTestRunner::class)
class ClimatePagesTest {
    private val resources get() = ApplicationProvider.getApplicationContext<WeatherApp>().resources

    /**
     * On day n of a month, the highest temperature is n / 2 and the lowest one 5 degrees less. Each value is there
     * once per year, so P10, median and P90 of a month with 31 days are the ones of day 4, 16 and 28.
     *
     * It rains 10 mm on the first 10 days, and 2 days more in 2024. Gusts reach 60 km/h on 3 days and never 75 km/h.
     */
    private fun day(date: LocalDate) = DayClimate(
        date, maxTemperature = date.dayOfMonth / 2.0, minTemperature = date.dayOfMonth / 2.0 - 5,
        // Each year is 1 degree warmer than the one before.
        meanTemperature = date.dayOfMonth / 2.0 - 2.5 + (date.year - 2024),
        precipitation = if (date.dayOfMonth <= 10 || date.year == 2024 && date.dayOfMonth <= 12) 10.0 else 0.4,
        snowfall = 0.0, snowDepth = 0.0, windGusts = if (date.dayOfMonth <= 3) 60.0 else 20.0,
        sunshine = 7_200.0, daylight = 29_700.0 + date.dayOfMonth * 120,
    )

    private val simple = placeClimate { day(it) }
    private fun pages(vararg places: Pair<String, PlaceClimate>, units: Units = Units()) = climatePages(
        places.mapIndexed { slot, (name, climate) -> PlaceKey(name, slot.takeIf { places.size > 1 }) to climate }, units, resources,
    )

    private fun ClimatePages.row(label: String) = months[0].table.single { it.label == label }.values

    @Test
    fun `one place in January`() {
        val january = pages("Paris" to simple).months[0]
        assertEquals("Days are usually 2° to 14°, nights -3° to 9°", january.temperature.sentence)
        assertEquals("Day: usually 2° to 14°, median 8°", january.temperature.groups[0].strips.single()!!.description)
        val facts = january.facts!!
        // 10, 12 and 10 days. The small rain on the other days counts for the sum only: 108.4, 127.6 and 108.4 mm.
        assertEquals("Rain or snow on 11 days out of 31 on average", facts.rain!!.sentence)
        assertEquals("The whole month has 115 mm on average. Days with less than 1 mm do not count as rainy.", facts.rain.total!!.text)
        assertEquals(emptyList<Phrase>(), facts.snow)
        val wind = listOf("Gusts of 50 km/h or more on 3 days on average", "No gusts of 75 km/h or more in these years")
        assertEquals(wind, facts.wind.map { it.text })
        assertEquals(
            listOf("Day length on the 1st 8 h 17 min", "Day length at the end 9 h 17 min", "Sunshine per day 2 h"),
            facts.light.map { "${it.label} ${it.value.text}" },
        )
        assertEquals(
            listOf(
                "Warmest: 2025, 6.5° on average. Coldest: 2023, 4.5°.",
                "Best: 2023, 2025, rain or snow on 10 days. Worst: 2024, 12 days.",
            ),
            january.extremes.single(),
        )
        assertTrue(january.table.isEmpty())
    }

    @Test
    @Config(qualifiers = "zh")
    fun `the same in Chinese`() {
        val pages = pages("巴黎" to simple)
        val january = pages.months[0]
        // The sentences of docs/07-climate.md.
        assertEquals("白天通常 2° 到 14°，夜间通常 -3° 到 9°", january.temperature.sentence)
        assertEquals("平均 31 天里有 11 天下雨或下雪", january.facts!!.rain!!.sentence)
        assertEquals("整月平均降水 115 mm。降水不到 1 mm 的日子不算雨雪天。", january.facts.rain!!.total!!.text)
        assertEquals("平均有 3 天的阵风达到 50 km/h 或更强", january.facts.wind.first().text)
        assertEquals(Phrase("8 小时 17 分钟", "8小时17分钟"), january.facts.light.first().value)
        assertEquals("最暖的是 2025 年，平均 6.5°；最冷的是 2023 年，平均 4.5°。", january.extremes.single().first())
        assertEquals("最好的是 2023、2025 年，10 天下雨或下雪；最差的是 2024 年，有 12 天。", january.extremes.single().last())
        val note = "基于 2023–2025 年的再分析数据。这是气候统计，不是预报。山区、海岸和峡湾地区的局部偏差可能较大。"
        assertEquals(note, pages.note)
        assertEquals("3 月 14 日", pages.year.temperature.steps[31 + 29 + 13])
    }

    @Test
    fun `all numbers are in the units of the user`() {
        val units = Units(TemperatureUnit.Fahrenheit, WindUnit.MilesPerHour, PrecipitationUnit.Inches)
        val pages = pages("Paris" to simple, units = units)
        val january = pages.months[0]
        assertEquals("Days are usually 36° to 57°, nights 27° to 48°", january.temperature.sentence)
        // Round in the unit of the user, and in the same places for every month.
        assertEquals(listOf("30°", "40°", "50°"), january.temperature.ticks)
        val rain = january.facts!!.rain!!.total!!.text
        assertEquals("The whole month has 4.52 in on average. Days with less than 0.04 in do not count as rainy.", rain)
        assertEquals("Gusts of 31 mph or more on 3 days on average", january.facts.wind.first().text)
        assertEquals("Warmest: 2025, 43.7° on average. Coldest: 2023, 40.1°.", january.extremes.single().first())
        assertTrue(pages.year.rain.ticks.last().endsWith(" in"))
        assertEquals("41.7°", pages.year.table.first().values.single())
    }

    @Test
    fun `a screen reader says the units as words`() {
        val facts = pages("Paris" to simple).months[0].facts!!
        val rain = facts.rain!!.total!!.spoken
        assertEquals("The whole month has 115 millimeters on average. Days with less than 1 millimeter do not count as rainy.", rain)
        assertEquals("Gusts of 50 kilometers per hour or more on 3 days on average", facts.wind.first().spoken)
        assertEquals(listOf("8 hours, 17 minutes", "9 hours, 17 minutes", "2 hours"), facts.light.map { it.value.spoken })
        val both = pages("Paris" to simple, "Rome" to simple)
        assertEquals("January: Paris 115 millimeters, Rome 115 millimeters", both.year.rain.months[0])
        val gusts = both.months[0].table.first { "gusts" in it.label }
        assertEquals("Days with gusts of 50 km/h or more", gusts.label)
        assertEquals("Days with gusts of 50 kilometers per hour or more: Paris 3, Rome 3", gusts.description)
    }

    @Test
    fun `snow is only mentioned when there is snow`() {
        val snowy = placeClimate { day(it).copy(snowfall = if (it.dayOfMonth <= 5) 3.0 else 0.0, snowDepth = it.dayOfMonth * 2.0) }
        fun sentences(climate: PlaceClimate, month: Int = 0) = pages("A" to climate).months[month].facts!!.snow.map { it.text }
        assertEquals(listOf("Fresh snow on 5 days on average", "Snow on the ground: usually 32 cm, at most 62 cm"), sentences(snowy))
        val rare = placeClimate { day(it).copy(snowDepth = if (it.dayOfMonth == 1) 4.0 else 0.0) }
        assertEquals(listOf("No fresh snow in these years", "Usually no snow on the ground, at most 4 cm"), sentences(rare))
        // Traces, once in three years.
        val traces = placeClimate { day(it).copy(snowfall = if (it == LocalDate.of(2023, 1, 5)) 0.07 else 0.0, snowDepth = 0.2) }
        val fewTraces = listOf("Fresh snow on less than 1 day of the month on average", "The snow does not stay on the ground")
        assertEquals(fewTraces, sentences(traces))
        assertEquals(emptyList<String>(), sentences(traces, month = 1))
    }

    /** On January 5 in 2023 only: rain, snow and a storm. */
    private val rare = placeClimate {
        val isBad = it == LocalDate.of(2023, 1, 5)
        day(it).copy(precipitation = if (isBad) 9.0 else 0.0, snowfall = if (isBad) 2.0 else 0.0, windGusts = if (isBad) 80.0 else 10.0)
    }

    private fun sentences(climate: PlaceClimate): List<String> =
        pages("A" to climate).months[0].facts!!.run { listOf(rain!!.sentence) + snow.take(1).map { it.text } + wind.map { it.text } }

    @Test
    fun `less than one day has sentences of its own`() {
        val expected = listOf(
            "Rain or snow on less than 1 day of the month on average", "Fresh snow on less than 1 day of the month on average",
            "Gusts of 50 km/h or more on less than 1 day of the month on average",
            "Gusts of 75 km/h or more on less than 1 day of the month on average",
        )
        assertEquals(expected, sentences(rare))
        assertEquals("<1", pages("A" to rare, "B" to simple).row("Days with rain or snow").first())
        val year = pages("A" to rare).year.table.single { it.label == "Days with rain or snow per year" }
        assertEquals("less than 1 day", year.values.single())
    }

    @Test
    @Config(qualifiers = "zh")
    fun `less than one day has sentences of its own in Chinese`() {
        val expected = listOf(
            "整个月下雨或下雪的日子平均不到 1 天", "整个月下雪的日子平均不到 1 天", "阵风达到 50 km/h 或更强的日子平均不到 1 天",
            "阵风达到 75 km/h 或更强的日子平均不到 1 天",
        )
        assertEquals(expected, sentences(rare))
        // A space stands beside a number or a Latin word only.
        val oneDay = placeClimate {
            day(it).copy(precipitation = if (it.dayOfMonth == 9) 9.0 else 0.0, windGusts = if (it.dayOfMonth == 9) 80.0 else 9.0)
        }
        val betweenLetters = Regex("[\\u3000-\\u9fff\\uff00-\\uffef] +[\\u3000-\\u9fff\\uff00-\\uffef]|  ")
        for (climate in listOf(rare, simple, oneDay)) {
            val pages = pages("A" to climate)
            val texts = pages.months.flatMap { month ->
                val facts = month.facts!!
                listOfNotNull(month.temperature.sentence, facts.rain?.sentence, facts.rain?.total?.text) +
                    (facts.snow + facts.wind).map { it.text } + month.extremes.single() + month.years.notes +
                    month.years.places.single().map { it.description }
            } + pages.note
            assertEquals(emptyList<String>(), texts.filter { betweenLetters in it })
        }
    }

    @Test
    fun `the only place of a comparison that has its data has its name at every number`() {
        val pages = climatePages(listOf(PlaceKey("Reykjavik", slot = 0) to simple), Units(), resources)
        val january = pages.months[0]
        assertNull("a sentence without a name", january.temperature.sentence)
        assertNull(january.facts)
        assertEquals("Reykjavik Day: usually 2° to 14°, median 8°", january.temperature.groups[0].strips.single()!!.description)
        assertEquals(listOf("11"), pages.row("Days with rain or snow"))
        assertEquals("Days with rain or snow: Reykjavik 11", january.table.first().description)
        assertTrue(pages.year.table.all { ": Reykjavik " in it.description })
        assertTrue(pages.year.temperature.months.all { ": Reykjavik " in it })
        assertTrue(pages.note, pages.note.startsWith("Reykjavik: based on reanalysis data of 2023–2025. "))
    }

    @Test
    fun `a desert, the polar night and the polar day`() {
        val desert = placeClimate { day(it).copy(precipitation = 0.0, windGusts = 10.0) }
        val facts = pages("A" to desert).months[0].facts!!
        assertEquals("Usually no rain or snow in the whole month", facts.rain!!.sentence)
        // One sentence is enough.
        assertEquals(listOf("No gusts of 50 km/h or more in these years"), facts.wind.map { it.text })
        assertEquals("No year had a day with rain or snow.", pages("A" to desert).months[0].extremes.single().last())
        val pole = placeClimate { day(it).copy(daylight = if (it.monthValue == 6) 86_400.0 else 0.0, sunshine = 0.0) }
        fun light(month: Int) = pages("A" to pole).months[month].facts!!.light.map { it.value.text }
        assertEquals("Sun is up all day", light(month = 5).first())
        assertEquals(listOf("Sun stays down", "Sun stays down", "0 min"), light(month = 0))
    }

    @Test
    fun `several places have one table instead of the sentences`() {
        val snowy = placeClimate { day(it).copy(snowfall = 1.0, snowDepth = 30.0, sunshine = null) }
        val pages = pages("Paris" to simple, "Tromsø" to snowy)
        val january = pages.months[0]
        assertNull(january.facts)
        assertNull(january.temperature.sentence)
        assertEquals(listOf(2, 2), january.temperature.groups.map { it.strips.size })
        assertEquals(listOf("11", "11"), pages.row("Days with rain or snow"))
        assertEquals(listOf("0", "31"), pages.row("Days with fresh snow"))
        assertEquals(listOf("0 cm", "30 cm"), pages.row("Snow on the ground, usually"))
        assertEquals(listOf("2 h", "–"), pages.row("Sunshine per day"))
        assertEquals("Days with fresh snow: Paris 0, Tromsø 31", january.table.single { it.label == "Days with fresh snow" }.description)
        assertEquals(2, january.extremes.size)
        // Without snow anywhere, nobody needs to read about it.
        assertEquals(january.table.size - 3, pages("A" to simple, "B" to simple).months[0].table.size)
        // Snow that melts at once has no depth.
        val melting = placeClimate { day(it).copy(snowfall = 1.0) }
        val table = pages("A" to simple, "B" to melting).months[0].table
        assertEquals(january.table.size - 2, table.size)
        assertEquals(listOf("0", "31"), table.single { it.label == "Days with fresh snow" }.values)
    }

    @Test
    fun `the note has the years that are really there`() {
        fun note(vararg years: List<Int>): String {
            val places = years.mapIndexed { place, its -> "ABC"[place].toString() to placeClimate(its) { day(it) } }
            return pages(*places.toTypedArray()).note
        }
        val meaning = "These are climate statistics, not a forecast. " +
            "In mountains, on coasts and in fjords, the real values can differ a lot."
        assertEquals("Based on reanalysis data of 2022–2024. $meaning", note(listOf(2022, 2023, 2024)))
        assertEquals("Based on reanalysis data of 2021, 2023–2024. $meaning", note(listOf(2021, 2023, 2024)))
        // One place was loaded last year, the other one now.
        assertEquals(
            "A: based on reanalysis data of 2022–2024. B: based on reanalysis data of 2023–2025. $meaning",
            note(listOf(2022, 2023, 2024), listOf(2023, 2024, 2025)),
        )
    }

    @Test
    fun `every year has a row, and the one that is not over is marked`() {
        val pages = pages("Paris" to placeClimate(until = LocalDate.of(2026, 2, 10)) { day(it) })
        val february = pages.months[1].years
        assertEquals(listOf("2023", "2024", "2025", "2026"), february.places.single().map { it.label })
        assertEquals("a leap year is among them", 29, february.days)
        assertEquals(listOf(28, 29, 28, 28), february.places.single().map { it.days.size })
        assertEquals("nothing is known after February 10", 10, february.places.single().last().days.count { it != null })
        assertEquals(listOf("The data of 2026 ends on February 10. It does not count for the numbers above."), february.notes)
        assertEquals(
            "2025: the highest temperature of a day is 7° on average, rain or snow on 10 days", february.places.single()[2].description,
        )
        // March has not come yet.
        assertEquals(listOf("2023", "2024", "2025"), pages.months[2].years.places.single().map { it.label })
        assertTrue(pages.months[2].years.notes.isEmpty())
    }

    @Test
    fun `the colours of the days mean the same in every row and at every place`() {
        val warmer = placeClimate { day(it).copy(maxTemperature = it.dayOfMonth / 2.0 + 20) }
        val card = pages("A" to simple, "B" to warmer).months[0].years
        val days = card.places.flatten().flatMap { it.days }.filterNotNull()
        assertEquals(0f, days.min(), 1e-6f)
        assertEquals(1f, days.max(), 1e-6f)
        // From 0.5° to 35.5°.
        assertEquals(listOf("1°", "36°"), listOf(card.coldest, card.warmest))
        // Day 21 at A and day 1 at B are 10 degrees apart.
        assertEquals(10f / 35, card.places[1][0].days[0]!! - card.places[0][0].days[20]!!, 1e-6f)
        // Where all days are alike, one degree does not look like summer and winter.
        val even = placeClimate { DayClimate(it, maxTemperature = 25.0 + it.dayOfMonth % 2, minTemperature = 20.0) }
        val shown = pages("A" to even).months[0].years.places.flatten().flatMap { it.days }.filterNotNull()
        assertEquals(0.1f, shown.max() - shown.min(), 1e-6f)
    }

    @Test
    fun `the whole year`() {
        val dry = placeClimate { day(it).copy(meanTemperature = 20.0, precipitation = null) }
        val year = pages("Paris" to simple, "Rome" to dry).year
        assertEquals(366, year.temperature.steps.size)
        assertEquals("February 29", year.temperature.steps[59])
        assertEquals("December 31", year.temperature.steps.last())
        assertEquals("20.0°", year.temperature.series[1].texts[200])
        assertEquals("Mean of the year", year.temperature.totalLabel)
        assertEquals(12, year.temperature.months.size)
        assertTrue(year.temperature.months[0], year.temperature.months[0].startsWith("January: Paris 5."))
        assertTrue(year.temperature.months[0], year.temperature.months[0].endsWith(", Rome 20.0°"))
        assertEquals("the unit stands once, at the top", 1, year.rain.ticks.count { "mm" in it })
        assertEquals("115 mm", year.rain.series[0].texts[0])
        assertEquals("January: Paris 115 millimeters, Rome –", year.rain.months[0])
        assertEquals("–", year.rain.series[1].total)
        assertEquals("one sentence, because nothing is known about Rome", 1, year.rain.description.lines().size)
        assertEquals(
            listOf(
                "Mean temperature", "Average high in the warmest month", "Average low in the coldest month",
                "Rain and snow per year", "Days with rain or snow per year", "Hours of sunshine per year",
            ),
            year.table.map { it.label },
        )
        assertEquals(listOf("128 days", "–"), year.table[4].values)
        // 2 hours on 365, 366 and 365 days.
        assertEquals(listOf("731 h", "731 h"), year.table[5].values)
    }

    @Test
    fun `this day last year`() {
        val day = DayClimate(LocalDate.of(2025, 12, 23), maxTemperature = 8.6, minTemperature = -0.4)
        assertEquals("9° / 0°", day.highLow(resources))
        assertEquals("47° / 31°", day.highLow(resources, TemperatureUnit.Fahrenheit))
        assertNull(day.copy(minTemperature = null).highLow(resources))
    }
}
