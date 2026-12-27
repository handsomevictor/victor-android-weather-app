package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class TrendRepositoryTest : RepositoryTestBase() {
    private val trends by lazy { TrendRepository(database.seasonal(), http, server.url("/"), testJson, clock, Dispatchers.Default) }

    private fun answer(response: MockResponse) {
        answers["/v1/seasonal"] = response
    }

    @Test
    fun `it is loaded once a day for each place`() = test {
        answer(MockResponse(body = fixture("openmeteo/seasonal.json")))
        phoneIsAt(eiffelTower)
        assertNull(trends.trend(eiffelTower).first())
        assertEquals(RefreshResult.Updated, trends.refresh(eiffelTower))
        assertEquals(6, trends.trend(eiffelTower).first()!!.weeks.size)

        clock.time += Duration.ofHours(23)
        assertEquals(RefreshResult.StillFresh, trends.refresh(eiffelTower))
        assertEquals(1, server.requestCount)

        val rio = GridPoint.of(-22.9519, -43.2105)
        phoneIsAt(rio)
        assertNull(trends.trend(rio).first())
        assertEquals(RefreshResult.Updated, trends.refresh(rio))
        phoneIsAt(eiffelTower)
        clock.time += Duration.ofHours(1)
        assertEquals(RefreshResult.Updated, trends.refresh(eiffelTower))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `an old trend stays when the next one cannot be loaded`() = test {
        answer(MockResponse(body = fixture("openmeteo/seasonal.json")))
        phoneIsAt(eiffelTower)
        trends.refresh(eiffelTower)
        val trend = trends.trend(eiffelTower).first()
        val failures = mapOf(
            FailureReason.UnreadableAnswer to MockResponse(body = """{"weekly":{}}"""),
            FailureReason.SourceError to MockResponse(code = 400),
            FailureReason.Unreachable to MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build(),
        )
        for ((reason, response) in failures) {
            clock.time += Duration.ofDays(1)
            answer(response)
            assertEquals(RefreshResult.Failed(reason), trends.refresh(eiffelTower))
            assertEquals(trend, trends.trend(eiffelTower).first())
        }
    }

    @Test
    fun `that the source has nothing for a place is also remembered for a day`() = test {
        answer(MockResponse(body = """{"timezone":"GMT","weekly":{"time":["2027-01-04"],"temperature_2m_anomaly":[null]}}"""))
        phoneIsAt(eiffelTower)
        repeat(2) { trends.refresh(eiffelTower) }
        assertEquals(0, trends.trend(eiffelTower).first()!!.weeks.size)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `old trends of places that are not saved are deleted`() = test {
        answer(MockResponse(body = fixture("openmeteo/seasonal.json")))
        val rio = GridPoint.of(-22.9519, -43.2105)
        phoneIsAt(rio)
        trends.refresh(rio)
        phoneIsAt(eiffelTower)
        clock.time += Duration.ofDays(6)
        trends.refresh(eiffelTower)
        assertNotNull("the phone can come back", trends.trend(rio).first())
        clock.time += Duration.ofDays(2)
        trends.refresh(eiffelTower)
        assertNull(trends.trend(rio).first())
    }
}
