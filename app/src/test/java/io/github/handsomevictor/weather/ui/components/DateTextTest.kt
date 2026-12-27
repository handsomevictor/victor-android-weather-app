package io.github.handsomevictor.weather.ui.components

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.RainOutlook
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DateTextTest {
    private val today = LocalDate.of(2026, 12, 26)

    private fun resources(languages: String): Resources {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return context.createConfigurationContext(Configuration().apply { setLocales(LocaleList.forLanguageTags(languages)) }).resources
    }

    private fun inAll(text: Resources.() -> String) = listOf("en-US", "en-GB", "zh-CN").map { resources(it).text() }

    @Test
    fun `a day is a date and never the name of a weekday`() {
        assertEquals(listOf("Dec 28", "28 Dec", "12月28日"), inAll { shortDate(today.plusDays(2)) })
        assertEquals(listOf("Dec 28", "28 Dec", "12/28"), inAll { tinyDate(today.plusDays(2)) })
        assertEquals(listOf("Dec 28", "28 Dec", "12月28日"), inAll { dayName(today.plusDays(2), today) })
        assertEquals(listOf("Dec 24", "24 Dec", "12月24日"), inAll { otherDayInSentence(today.minusDays(2), today) })
    }

    @Test
    fun `the days next to today have their own words`() {
        assertEquals(listOf("Yesterday", "Today", "Tomorrow"), (-1L..1L).map { resources("en-US").dayName(today.plusDays(it), today) })
        assertEquals(listOf("昨天", "今天", "明天"), (-1L..1L).map { resources("zh-CN").dayName(today.plusDays(it), today) })
        assertEquals(listOf("yesterday", "tomorrow"), listOf(-1L, 1L).map { resources("en-US").otherDayInSentence(today.plusDays(it), today) })
    }

    @Test
    fun `the hours below a chart are times`() {
        fun at(time: String) = ZonedDateTime.parse("2026-12-26T$time+05:30")
        assertEquals(listOf("14:00", "14:00", "14时"), inAll { hourLabel(at("14:00")) })
        assertEquals(listOf("09:00", "09:00", "9时"), inAll { hourLabel(at("09:00")) })
        assertEquals(listOf("00:00", "00:00", "0时"), inAll { hourLabel(at("00:00")) })
        // On a phone in Paris, the hours of a place in India begin at half past.
        assertEquals(listOf("14:30", "14:30", "14:30"), inAll { hourLabel(at("14:30")) })
        assertEquals(listOf("20:00", "20:00", "20时"), inAll { widestHourLabel() })
    }

    /** The app has English and Chinese texts. A French month in an English sentence would look like a mistake. */
    @Test
    fun `on a phone in another language a date has the language of the texts`() {
        assertEquals("Aug 1", resources("fr-FR").shortDate(LocalDate.of(2026, 8, 1)))
        assertEquals("8月1日", resources("fr-FR,zh-CN").shortDate(LocalDate.of(2026, 8, 1)))

        val now = Instant.parse("2026-12-26T12:00:00Z")
        fun minutes(count: Long) = Duration.ofMinutes(count)
        val rain = RainOutlook.Starts(now + minutes(20), minutes(90))
        assertEquals("Rain in about 20 minutes, for about 1.5 hours", rain.sentence(resources("de-DE"), now, ZoneOffset.UTC, snow = false))
        val hours = List(48) { ChartHour(now + minutes(60L * it), 5.0, if (it == 30) 80 else 0) }
        val spoken = resources("de-DE").describe(hours.take(8), hours.drop(8), ZoneOffset.UTC, TemperatureUnit.Celsius)!!
        assertTrue(spoken, "Sunday" in spoken && "Sonntag" !in spoken)
    }
}
