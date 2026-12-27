package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.location.Position
import io.github.handsomevictor.weather.nextRequest
import io.github.handsomevictor.weather.testJson
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RepositoryTest : RepositoryTestBase() {
    @Test
    fun `saves a forecast and does not ask again within an hour`() = test {
        assertNull(forecasts.forecast(eiffelTower).first())
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Full))
        assertEquals(6.2, forecasts.forecast(eiffelTower).first()?.current?.temperature)

        clock.time += Duration.ofMinutes(59)
        assertEquals(RefreshResult.StillFresh, forecasts.refresh(eiffelTower, ForecastDetail.Full))
        assertEquals(RefreshResult.StillFresh, forecasts.refresh(eiffelTower, ForecastDetail.Widget))
        assertEquals(1, server.requestCount)
        clock.time += Duration.ofMinutes(1)
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Full))
    }

    @Test
    fun `old data stays when a refresh fails`() = test {
        forecasts.refresh(eiffelTower, ForecastDetail.Full)
        val saved = forecasts.forecast(eiffelTower).first()
        for ((answer, reason) in listOf(
            MockResponse(code = 404) to FailureReason.SourceError,
            MockResponse(body = "<html>") to FailureReason.UnreadableAnswer,
            MockResponse(body = "{}") to FailureReason.UnreadableAnswer,
            MockResponse(code = 429) to FailureReason.Paused,
        )) {
            clock.time += Duration.ofHours(2)
            answers["/v1/forecast"] = answer
            assertEquals(RefreshResult.Failed(reason), forecasts.refresh(eiffelTower, ForecastDetail.Full))
            assertEquals(saved, forecasts.forecast(eiffelTower).first())
        }
    }

    @Test
    fun `a newer widget answer updates the full forecast without shortening it`() = test {
        forecasts.refresh(eiffelTower, ForecastDetail.Full)
        clock.time += Duration.ofHours(2)
        answers["/v1/forecast"] = MockResponse(
            body = fixture("openmeteo/forecast_widget.json").replace("\"temperature_2m\":6.2,", "\"temperature_2m\":9.9,"),
        )
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Widget))
        val forecast = forecasts.forecast(eiffelTower).first()!!
        assertEquals(9.9, forecast.current?.temperature)
        assertEquals(84, forecast.current?.humidity)
        assertEquals(15, forecast.days.size)
        assertEquals(clock.time, forecast.fetchedAt)
        assertTrue(forecast.hours.size > 300)
    }

    /** A widget does not ask for them. So its older answer must not hide those of the app. */
    @Test
    fun `an older widget answer hides nothing of the full forecast`() = test {
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_widget.json"))
        forecasts.refresh(eiffelTower, ForecastDetail.Widget)
        clock.time += Duration.ofHours(2)
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_full.json"))
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Full))
        val alone = parseForecast(testJson, fixture("openmeteo/forecast_full.json"), clock.time)
        val both = forecasts.forecast(eiffelTower).first()!!
        assertTrue(alone.hours.first().visibility != null && alone.days.first().precipitation != null)
        assertEquals(alone.hours, both.hours.filter { hour -> alone.hours.any { it.time == hour.time } })
        assertEquals(alone.days, both.days.filter { day -> alone.days.any { it.date == day.date } })
        assertEquals(both.hours.sortedBy { it.time }.distinctBy { it.time }, both.hours)
    }

    /** The open app and the widget must not say different things about the same hour. */
    @Test
    fun `the weather and the rain of a newer widget answer replace the older ones`() = test {
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_widget_details.json"))
        clock.time = Instant.ofEpochSecond(1_798_245_300)
        forecasts.refresh(eiffelTower, ForecastDetail.Full)
        val old = forecasts.forecast(eiffelTower).first()!!
        clock.time += Duration.ofHours(2)
        answers["/v1/forecast"] = MockResponse(
            body = fixture("openmeteo/forecast_widget_details.json").replace("\"weather_code\":[61,", "\"weather_code\":[73,").replace("[0.00,0.00,", "[0.00,1.5,")
                .replace("\"uv_index_max\":[1.4", "\"uv_index_max\":[5.5").replace(old.days.first().sunset!!.epochSecond.toString(), "1798300000"),
        )
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Widget))
        val new = forecasts.forecast(eiffelTower).first()!!
        assertEquals(73, new.hours.first().weatherCode)
        assertEquals(1.5, new.hours.first().precipitation)
        assertEquals(5.5, new.days.first().uvIndex)
        assertEquals(Instant.ofEpochSecond(1_798_300_000), new.days.first().sunset)
        assertEquals(old.hours.size, new.hours.size)
    }

    @Test
    fun `only two decimals of the position are sent`() = test {
        key = "k"
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        val (forecast, others) = List(server.requestCount) { server.nextRequest().url }.partition { it.encodedPath == "/v1/forecast" }
        assertEquals("48.86", forecast.single().queryParameter("latitude"))
        assertEquals("2.29", forecast.single().queryParameter("longitude"))
        // Stations are chosen on the phone, so the other source never learns the position.
        assertTrue(others.isNotEmpty() && others.none { url -> url.toString().contains("48.") })
    }

    @Test
    fun `without a key no station is asked`() = test {
        assertEquals(RefreshResult.StillFresh, observations.refresh(eiffelTower))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `tries the next station when the closest has no temperature`() = test {
        key = "k"
        answers["/DPObs/v2/station/infrahoraire-6m"] = MockResponse(body = "[]")
        assertEquals(RefreshResult.StillFresh, observations.refresh(eiffelTower))
        val asked = List(server.requestCount) { server.nextRequest() }
        // Longchamp is closer than Montsouris. Orly is more than 15 km away.
        assertEquals(listOf("75116008", "75114001", "75114007"), asked.drop(1).map { it.url.queryParameter("id_station") })
        assertTrue(asked.all { it.headers["apikey"] == "k" })
        assertNull(observations.observation(eiffelTower).first())

        clock.time += Duration.ofMinutes(5)
        answers["/DPObs/v2/station/infrahoraire-6m"] = MockResponse(body = fixture("meteofrance/observation_v2_from_documentation.json"))
        assertEquals(RefreshResult.Updated, observations.refresh(eiffelTower))
        assertEquals("LONGCHAMP", observations.observation(eiffelTower).first()?.stationName)
        assertEquals(RefreshResult.StillFresh, observations.refresh(eiffelTower))
    }

    @Test
    fun `a small move and the uncertainty of the position keep the current location`() = test {
        suspend fun locate() = weather.refreshCurrentLocation(ForecastDetail.Full, background = false).place?.point?.id
        assertEquals("48.86,2.29", locate())
        // 3 km away. That is more than 2 km, but the phone may not have moved.
        position = Position(GridPoint.of(48.86, 2.25), uncertaintyKm = 2.0)
        assertEquals("48.86,2.29", locate())
        position = Position(GridPoint.of(48.86, 2.25), uncertaintyKm = 0.1)
        assertEquals("48.86,2.25", locate())
        position = Position(GridPoint.of(48.80, 2.12), uncertaintyKm = 2.0)
        assertEquals("48.80,2.12", locate())
        position = null
        assertEquals("48.80,2.12", locate())
        assertEquals("Paris", places.all.first().single().name)
    }

    @Test
    fun `without a connection the old place and its forecast stay until the new one has a forecast`() = test {
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        clock.time += Duration.ofHours(3)
        position = Position(GridPoint.of(45.76, 4.84), uncertaintyKm = 2.0)
        val working = answers.put("/v1/forecast", MockResponse(code = 404))!!
        val failed = weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        assertEquals(RefreshResult.Failed(FailureReason.SourceError), failed.result)
        assertEquals(eiffelTower, failed.place?.point)
        assertEquals(eiffelTower, places.all.first().single().point)
        assertEquals(6.2, weather.weather(eiffelTower).first()?.current?.conditions?.temperature)

        answers["/v1/forecast"] = working
        assertEquals("45.76,4.84", weather.refreshCurrentLocation(ForecastDetail.Full, background = false).place?.point?.id)

        // Back again without a connection: that forecast is old, but it is there.
        answers["/v1/forecast"] = MockResponse(code = 404)
        clock.time += Duration.ofHours(3)
        position = Position(eiffelTower, uncertaintyKm = 2.0)
        assertEquals(eiffelTower, weather.refreshCurrentLocation(ForecastDetail.Full, background = false).place?.point)
    }

    @Test
    fun `a place gets the time zone of its forecast, and forecasts of old places are deleted`() = test {
        position = Position(GridPoint.of(-22.91, -43.21), uncertaintyKm = 2.0)
        answers["/v1/forecast"] = MockResponse(body = fixture("openmeteo/forecast_full.json").replace("Europe/Paris", "America/Sao_Paulo"))
        assertEquals("America/Sao_Paulo", weather.refreshCurrentLocation(ForecastDetail.Full, background = false).place?.timezone)

        clock.time += Duration.ofHours(23)
        position = Position(eiffelTower, uncertaintyKm = 2.0)
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        assertEquals("America/Sao_Paulo", database.forecasts().timezone("-22.91,-43.21"))
        clock.time += Duration.ofHours(2)
        weather.refreshCurrentLocation(ForecastDetail.Full, background = false)
        assertNull(database.forecasts().timezone("-22.91,-43.21"))
        assertEquals("America/Sao_Paulo", database.forecasts().timezone(eiffelTower.id))
    }

    @Test
    fun `the first place appears even when its forecast cannot be loaded`() = test {
        val found = position
        position = null
        assertEquals(CurrentLocationRefresh(null, null), weather.refreshCurrentLocation(ForecastDetail.Full, background = false))
        position = found
        answers["/v1/forecast"] = MockResponse(code = 404)
        assertEquals("Paris", weather.refreshCurrentLocation(ForecastDetail.Full, background = false).place?.name)
    }

    @Test
    fun `asking twice within a minute sends one request and says so`() = test {
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Full, maxAge = Duration.ZERO))
        assertEquals(RefreshResult.StillFresh, forecasts.refresh(eiffelTower, ForecastDetail.Full, maxAge = Duration.ZERO))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `without a network a refresh fails, also a moment after the last one`() = test {
        assertEquals(RefreshResult.Updated, forecasts.refresh(eiffelTower, ForecastDetail.Full, maxAge = Duration.ZERO))
        setNetwork(false)
        val failed = RefreshResult.Failed(FailureReason.NoConnection)
        assertEquals(failed, forecasts.refresh(eiffelTower, ForecastDetail.Full, maxAge = Duration.ZERO))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `times that do not exist are an unreadable answer`() = test {
        for ((field, value) in listOf("\"utc_offset_seconds\":3600" to "\"utc_offset_seconds\":999999", "\"time\":17" to "\"time\":99999999999999917")) {
            val broken = fixture("openmeteo/forecast_full.json").replace(field, value)
            assertNotEquals(fixture("openmeteo/forecast_full.json"), broken)
            answers["/v1/forecast"] = MockResponse(body = broken)
            clock.time += Duration.ofHours(2)
            assertEquals(RefreshResult.Failed(FailureReason.UnreadableAnswer), forecasts.refresh(eiffelTower, ForecastDetail.Full))
        }
    }

    @Test
    fun `an observation gets too old while the screen stays open`() = test {
        key = "k"
        // The observation is from 12:00. The next minute starts soon, so the test does not have to wait.
        clock.time = Instant.parse("2026-12-23T12:05:59.900Z")
        weather.refresh(eiffelTower, ForecastDetail.Full)
        val shown = Channel<CurrentWeather?>(Channel.UNLIMITED)
        coroutineScope {
            val screen = launch(Dispatchers.Default) { weather.weather(eiffelTower).collect { shown.send(it?.current) } }
            assertEquals("LONGCHAMP", shown.receive()?.station?.stationName)
            clock.time += Duration.ofMinutes(40)
            assertNull(withTimeout(15_000) { shown.receive() }!!.station)
            screen.cancel()
        }
    }
}
