package io.github.handsomevictor.weather.domain.climate

import io.github.handsomevictor.weather.data.remote.openmeteo.parseHistory
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Month
import kotlin.math.abs

/**
 * January in Reykjavik, from real answers. The expected numbers come from a calculation without any code of
 * this app. It is described in docs/api-notes.md.
 */
class RealMonthTest {
    private val january = monthClimate(
        Month.JANUARY,
        listOf(2023, 2024, 2025).flatMap { parseHistory(testJson, fixture("openmeteo/history_january_$it.json")).days },
    )

    private fun check(expected: Double, actual: Double?, name: String, tolerance: Double = 0.0006) =
        assertTrue(actual != null && abs(expected - actual) <= tolerance, "$name: $actual instead of $expected")

    @Test
    fun `the statistics are the ones that were calculated by hand`() {
        assertEquals(listOf(2023, 2024, 2025), january.years)
        assertEquals(31, january.length)
        check(-4.8, january.day?.low, "cold day")
        check(1.8, january.day?.median, "usual day")
        check(6.98, january.day?.high, "warm day")
        check(-11.54, january.night?.low, "cold night")
        check(-3.4, january.night?.median, "usual night")
        check(2.7, january.night?.high, "warm night")
        check(17.667, january.wetDays, "days with rain or snow")
        check(165.167, january.precipitation, "rain and snow in mm")
        check(17.667, january.snowfallDays, "days with snowfall")
        check(13.0, january.medianSnowDepth, "usual snow in cm")
        check(32.0, january.deepestSnow, "deepest snow in cm")
        check(14.667, january.gustyDays, "days with strong gusts")
        check(4.333, january.stormyDays, "days with a storm")
        check(15_952.0, january.firstDaylight, "daylight on January 1", tolerance = 0.5)
        check(25_232.0, january.lastDaylight, "daylight on January 31", tolerance = 0.5)
        check(3_284.0, january.sunshine, "sunshine per day", tolerance = 0.5)
    }

    @Test
    fun `and so are the ones of each year`() {
        val expected = mapOf(2023 to (-2.435 to 14.0), 2024 to (-0.116 to 21.0), 2025 to (-1.068 to 18.0))
        assertEquals(expected.keys.toList(), january.single.map { it.year })
        for (month in january.single) {
            val (mean, wetDays) = expected.getValue(month.year)
            check(mean, month.meanTemperature, "mean of ${month.year}")
            check(wetDays, month.wetDays, "days with rain or snow in ${month.year}")
        }
    }
}
