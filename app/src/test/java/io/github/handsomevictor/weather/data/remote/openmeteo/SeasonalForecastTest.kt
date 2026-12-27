package io.github.handsomevictor.weather.data.remote.openmeteo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.WeekTrend
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class SeasonalForecastTest {
    private val answer = fixture("openmeteo/seasonal.json")
    private fun parse(text: String) = parseSeasonal(testJson, text, Instant.EPOCH)
    private fun weeksShownAt(time: String) = parse(answer).afterDailyForecast(Instant.parse(time)).map { it.start.toString() }

    @Test
    fun `it asks for the differences and nothing else`() {
        val url = seasonalUrl("https://seasonal-api.open-meteo.com/".toHttpUrl(), GridPoint.of(48.8584, 2.2945))
        assertEquals(
            "https://seasonal-api.open-meteo.com/v1/seasonal?latitude=48.86&longitude=2.29&timezone=auto" +
                "&weekly=temperature_2m_anomaly%2Cprecipitation_anomaly",
            url.toString(),
        )
    }

    @Test
    fun `a real answer has values for six weeks`() {
        val trend = parse(answer)
        assertEquals(ZoneId.of("Europe/Paris"), trend.zone)
        assertEquals(6, trend.weeks.size)
        assertEquals(WeekTrend(LocalDate.of(2026, 12, 21), 2.1, 1.0), trend.weeks.first())
        assertEquals(WeekTrend(LocalDate.of(2027, 1, 18), 0.8, -1.7), trend.weeks[4])
    }

    @Test
    fun `the third to the sixth week are counted from the current one`() {
        val fromThird = listOf("2027-01-04", "2027-01-11", "2027-01-18", "2027-01-25")
        assertEquals(fromThird, weeksShownAt("2026-12-23T12:00:00Z"))
        assertEquals(fromThird, weeksShownAt("2026-12-27T22:59:00Z"))
        // Monday has begun in Paris. The answer from last week has only three of the weeks.
        assertEquals(fromThird.drop(1), weeksShownAt("2026-12-27T23:00:00Z"))
        assertEquals(emptyList<String>(), weeksShownAt("2027-03-01T12:00:00Z"))
    }

    /** The source writes the moment Monday 00:00 UTC as a date in the time zone of the place. West of Greenwich that is still Sunday. */
    @Test
    fun `the weeks start on Monday everywhere`() {
        val rio = fixture("openmeteo/seasonal_west.json")
        assertTrue("2026-12-20" in rio && LocalDate.of(2026, 12, 20).dayOfWeek == DayOfWeek.SUNDAY, "the source says Sunday")
        val trend = parse(rio)
        assertEquals(ZoneId.of("America/Sao_Paulo"), trend.zone)
        assertEquals(List(6) { DayOfWeek.MONDAY }, trend.weeks.map { it.start.dayOfWeek })
        assertEquals(LocalDate.of(2026, 12, 21), trend.weeks.first().start)
        val shown = trend.afterDailyForecast(Instant.parse("2026-12-24T12:00:00Z")).map { it.start.toString() }
        assertEquals(listOf("2027-01-04", "2027-01-11", "2027-01-18", "2027-01-25"), shown, "none of the four weeks is missing")
    }

    @Test
    fun `impossible values and weeks without any are left out`() {
        val weeks = parse(
            """{"timezone":"Nowhere/Nothing","utc_offset_seconds":3600,"weekly":{"time":["2027-01-04","2027-01-11","2027-01-18"],
            "temperature_2m_anomaly":[null,-99.0,1.0],"precipitation_anomaly":[null,3.0]}}""",
        )
        assertEquals(
            listOf(WeekTrend(LocalDate.of(2027, 1, 11), null, 3.0), WeekTrend(LocalDate.of(2027, 1, 18), 1.0, null)), weeks.weeks,
        )
        assertEquals("+01:00", weeks.zone.id)
    }

    @Test
    fun `an answer without weeks is not a trend`() {
        assertThrows(SerializationException::class.java) { parse("""{"timezone":"Europe/Paris"}""") }
    }
}
