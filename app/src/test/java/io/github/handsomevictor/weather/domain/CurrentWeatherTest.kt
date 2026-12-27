package io.github.handsomevictor.weather.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class CurrentWeatherTest {
    private val now = Instant.parse("2026-12-23T12:00:00Z")
    private val model = CurrentConditions(now, 5.0, windSpeed = 10.0, windDirection = 90, windGusts = 20.0, humidity = 80, precipitation = 0.0)
    private val station = StationObservation(
        "75114001", "PARIS-MONTSOURIS", 5.0, now - Duration.ofMinutes(9),
        temperature = 7.0, windSpeed = 12.0, windDirection = 180, windGusts = 30.0, humidity = 70, precipitation = 0.2,
    )

    private fun choose(observation: StationObservation?) = chooseCurrentWeather(model, observation, now)!!
    private fun assertModel(observation: StationObservation?) = assertEquals(CurrentWeather(model, null), choose(observation))

    @Test
    fun `uses a station that is close and recent`() {
        val result = choose(station)
        assertEquals(7.0, result.conditions.temperature)
        assertEquals(station, result.station)
        assertTrue(result.rainMeasured)
    }

    @Test
    fun `without a key there is no observation, so the model is used`() = assertModel(null)

    @Test
    fun `a station more than 15 km away is not used`() {
        assertModel(station.copy(distanceKm = 15.1))
        assertEquals(7.0, choose(station.copy(distanceKm = 15.0)).conditions.temperature)
    }

    @Test
    fun `an observation older than 30 minutes is not used`() {
        assertModel(station.copy(time = now - Duration.ofMinutes(31)))
        assertEquals(7.0, choose(station.copy(time = now - Duration.ofMinutes(30))).conditions.temperature)
    }

    @Test
    fun `a station without a temperature is not used`() = assertModel(station.copy(temperature = null))

    @Test
    fun `a missing value comes from the model`() {
        val result = choose(station.copy(humidity = null, precipitation = null))
        assertEquals(80, result.conditions.humidity)
        assertEquals(0.0, result.conditions.precipitation)
        assertFalse(result.rainMeasured)
    }

    @Test
    fun `speed, direction and gusts always come from the same source`() {
        val noSpeed = choose(station.copy(windSpeed = null)).conditions
        assertEquals(listOf(10.0, 90, 20.0), listOf(noSpeed.windSpeed, noSpeed.windDirection, noSpeed.windGusts))
        assertNull(choose(station.copy(windGusts = null)).conditions.windGusts)
    }

    @Test
    fun `without any data there is nothing to show`() = assertNull(chooseCurrentWeather(null, null, now))
}
