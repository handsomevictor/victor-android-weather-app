package io.github.handsomevictor.weather.data.remote

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.historyUrl
import io.github.handsomevictor.weather.data.remote.openmeteo.parseHistory
import io.github.handsomevictor.weather.data.remote.openmeteo.recentDaysUrl
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.math.roundToInt

class ArchiveHistoryTest {
    private val eiffelTower = GridPoint.of(48.8584, 2.2945)
    private val base = "https://example.org/".toHttpUrl()

    /** @param offset of the place in seconds. The times are its midnights. */
    private fun answer(offset: Int, daily: String, hourly: String = """"time":[]""") =
        parseHistory(testJson, """{"utc_offset_seconds":$offset,"daily":{$daily},"hourly":{$hourly}}""").days

    @Test
    fun `asks for one place with rounded coordinates, in the time zone of the place`() {
        val url = historyUrl(base, eiffelTower, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))
        assertEquals("/v1/archive", url.encodedPath)
        assertEquals(listOf("48.86", "2.29"), listOf("latitude", "longitude").map(url::queryParameter))
        assertEquals(listOf("2024-01-01", "2024-12-31", "auto"), listOf("start_date", "end_date", "timezone").map(url::queryParameter))
        // Snow depth is the only value that has no daily form.
        assertEquals("snow_depth", url.queryParameter("hourly"))
        assertEquals(8, url.queryParameter("daily")!!.split(",").size)

        val recent = recentDaysUrl(base, eiffelTower, 6)
        assertEquals("/v1/forecast", recent.encodedPath)
        assertEquals(listOf("6", "1"), listOf("past_days", "forecast_days").map(recent::queryParameter))
        assertEquals(url.queryParameter("daily"), recent.queryParameter("daily"))
    }

    @Test
    fun `a day is a date at the place, wherever the phone is`() {
        // Midnight on March 1, 2024: in Reykjavik, in Auckland and in Honolulu.
        val midnight = LocalDate.of(2024, 3, 1).toEpochDay() * 86_400
        for (offset in listOf(0, 13 * 3_600, -10 * 3_600, 5 * 3_600 + 1_800)) {
            val days = answer(offset, """"time":[${midnight - offset - 86_400},${midnight - offset}],"temperature_2m_max":[1.0,2.0]""")
            assertEquals(listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 1)), days.map { it.date })
            assertEquals(listOf(1.0, 2.0), days.map { it.maxTemperature })
        }
    }

    /** The highest temperature and the snow in cm of some days. */
    private fun List<DayClimate>.at(vararg dates: String) =
        dates.map { date -> single { "${it.date}" == date }.let { it.maxTemperature to it.snowDepth?.roundToInt() } }

    private fun List<DayClimate>.assertDates(first: String, count: Int) =
        assertEquals(List(count) { LocalDate.parse(first).plusDays(it.toLong()) }, map { it.date })

    // The source gives one difference to UTC for a whole answer: the one at the moment of the request. These are real
    // answers. The expected values come from the same requests with dates that the source has written itself.

    @Test
    fun `asked in winter, the days of the summer have the right date`() {
        // Longyearbyen, one hour before UTC in the answer, two in truth from March 31 on. And a February with 29 days.
        val days = parseHistory(testJson, fixture("openmeteo/history_spring.json")).days
        days.assertDates("2024-02-28", 34)
        assertEquals(listOf(1.8 to 105, -5.1 to 104), days.at("2024-02-29", "2024-03-01"))
        assertEquals(listOf(-19.1 to 113, -17.3 to 114, -14.6 to 114), days.at("2024-03-30", "2024-03-31", "2024-04-01"))
    }

    @Test
    fun `asked in summer, the days of the winter have the right date`() {
        // Auckland, 13 hours before UTC in the answer, 12 in truth from April 6 on.
        val days = parseHistory(testJson, fixture("openmeteo/history_autumn.json")).days
        days.assertDates("2025-04-01", 10)
        assertEquals(listOf(21.6 to 0, 20.9 to 0, 20.7 to 0), days.at("2025-04-05", "2025-04-06", "2025-04-07"))
        assertEquals(listOf(0.2, 6.0, 1.1), days.subList(4, 7).map { it.precipitation })
    }

    @Test
    fun `the forecast source answers for the last days in the same form`() {
        val days = parseHistory(testJson, fixture("openmeteo/history_recent.json")).days
        days.assertDates("2026-12-18", 6)
        assertTrue(days.all { day -> day.values().none { it == null } })
        assertEquals(listOf(-1.5, 5.5, 1.82, 54.0), days[2].run { listOf(meanTemperature, precipitation, snowfall, windGusts) })
    }

    @Test
    fun `the snow of a day is its deepest hour, in centimeters`() {
        val first = LocalDate.of(2025, 1, 10).toEpochDay() * 86_400 - 3_600
        val hours = (0 until 72).map { first + it * 3_600L }
        // No values on the second day, and none at all in some hours.
        val depths = hours.indices.map { if (it in 24..47 || it % 5 == 0) "null" else "${0.01 * (it % 24)}" }
        val days = answer(
            3_600, """"time":[$first,${first + 86_400},${first + 172_800}],"temperature_2m_max":[0,0,0]""",
            """"time":$hours,"snow_depth":$depths""",
        )
        assertEquals(23.0, days[0].snowDepth!!, 1e-9)
        assertNull(days[1].snowDepth)
        // The last hour of the third day has no value.
        assertEquals(23.0, days[2].snowDepth!!, 1e-9)
    }

    @Test
    fun `values that cannot be true are not there`() {
        val days = answer(
            0,
            """"time":[0,86400],"temperature_2m_max":[99.9,null],"temperature_2m_min":[-120,-20],"temperature_2m_mean":[3.5],
            "precipitation_sum":[-1,0],"snowfall_sum":[null,0.07],"wind_gusts_10m_max":[900,61.2],"sunshine_duration":[90000,0],
            "daylight_duration":[86400,0]""",
            // The depth of a glacier.
            """"time":[0,86400],"snow_depth":[31.5,0.0]""",
        )
        val (first, second) = days
        assertEquals(listOf(null, null, 3.5, null, null, null, null, null, 86_400.0), first.values())
        assertEquals(listOf(null, -20.0, null, 0.0, 0.07, 0.0, 61.2, 0.0, 0.0), second.values())
    }

    private fun DayClimate.values() =
        listOf(maxTemperature, minTemperature, meanTemperature, precipitation, snowfall, snowDepth, windGusts, sunshine, daylight)

    @Test
    fun `an answer without days has no days`() {
        assertTrue(parseHistory(testJson, "{}").days.isEmpty())
        assertTrue(answer(0, """"time":[]""").isEmpty())
    }
}
