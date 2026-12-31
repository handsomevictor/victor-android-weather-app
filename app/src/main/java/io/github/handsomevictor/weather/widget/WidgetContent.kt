package io.github.handsomevictor.weather.widget

import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.CurrentConditions
import io.github.handsomevictor.weather.domain.DataAge
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.Forecast
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.begins
import io.github.handsomevictor.weather.domain.chartHours
import io.github.handsomevictor.weather.domain.hourAt
import io.github.handsomevictor.weather.domain.ifCurrent
import io.github.handsomevictor.weather.domain.isSnowAt
import io.github.handsomevictor.weather.domain.nextDays
import io.github.handsomevictor.weather.domain.noticeableCondition
import io.github.handsomevictor.weather.domain.rainIsNear
import io.github.handsomevictor.weather.domain.rainOutlook
import io.github.handsomevictor.weather.domain.skyAt
import io.github.handsomevictor.weather.domain.sunIsUpAt
import io.github.handsomevictor.weather.domain.temperatureAt
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

enum class WidgetState {
    /** There is no weather that could be shown, and somebody is looking for it: a circle turns. */
    Loading,
    Fresh,

    /** 3 to 12 hours old: grey. */
    Stale,

    /** Too old, or there is no data: "--" and a request to tap. */
    Expired,
}

/** One hour in a widget. */
data class WidgetHour(val hour: ChartHour, val condition: WeatherCondition?, val isDay: Boolean)

/** What a widget shows apart from the clock, which runs without us. */
data class WidgetContent(
    val state: WidgetState,
    val now: Instant,
    val zone: ZoneId = ZoneOffset.UTC,
    /** The name of the place, only the town. Null when nobody knows it. */
    val place: String? = null,
    /** The clocks at the place show another time than the phone. */
    val isElsewhere: Boolean = false,
    val temperature: Double? = null,
    val feelsLike: Double? = null,
    val condition: WeatherCondition? = null,
    val isDay: Boolean = true,
    val sky: Sky? = null,
    val today: DayForecast? = null,
    /** In km/h. */
    val windSpeed: Double? = null,
    val humidity: Int? = null,
    val rain: RainOutlook = RainOutlook.Unknown,
    /** What [rain] speaks about is snow. */
    val isSnow: Boolean = false,
    val hours: List<WidgetHour> = emptyList(),
    val days: List<DayForecast> = emptyList(),
    /** Rain is likely soon, so newer data is worth more than usual. */
    val rainIsNear: Boolean = false,
    /** When it looks different although nothing new was loaded. Null when it stays as it is. */
    val changesAt: Instant? = null,
) {
    companion object {
        /**
         * @param tried no refresh is running, and one has ended before, with or without success.
         * @param zone of the phone, because the clock next to the chart shows its time.
         * @param place its name, or empty when nobody knows it.
         */
        fun of(weather: PlaceWeather?, tried: Boolean, now: Instant, zone: ZoneId, place: String? = null): WidgetContent {
            val nothing = WidgetContent(if (tried) WidgetState.Expired else WidgetState.Loading, now)
            if (weather == null) return nothing
            val forecast = weather.forecast
            val current = weather.current?.conditions?.ifCurrent(now)
            val temperature = forecast.temperatureAt(now, current)
            val chart = forecast.chartHours(now, temperature, HOURS)
            val state = when (DataAge.of(forecast.fetchedAt, now)) {
                DataAge.Fresh -> WidgetState.Fresh
                DataAge.Stale -> WidgetState.Stale
                DataAge.Expired -> WidgetState.Expired
            }
            if (state == WidgetState.Expired || chart.isEmpty()) return nothing
            val condition = WeatherCondition.of(current?.weatherCode ?: forecast.hourAt(now)?.weatherCode)
            val conditions = forecast.hours.associate { it.time to it.noticeableCondition }
            val measured = weather.current?.rainMeasured == true
            val rain = rainOutlook(now, forecast, measured, condition)
            // Not the date of the phone: the place can be a saved one on the other side of the world. The sun and the warmest hour follow its own day.
            val today = now.atZone(forecast.zone).toLocalDate()
            return WidgetContent(
                state, now, zone, place?.trim()?.ifEmpty { null },
                isElsewhere = forecast.zone.rules.getOffset(now) != zone.rules.getOffset(now),
                temperature = temperature,
                feelsLike = current?.apparentTemperature,
                condition = condition,
                isDay = forecast.isDayAt(now, current),
                sky = forecast.skyAt(now, current, measured).takeIf { state == WidgetState.Fresh },
                today = forecast.days.firstOrNull { it.date == today },
                windSpeed = current?.windSpeed,
                humidity = current?.humidity,
                rain = rain,
                isSnow = if (rain == RainOutlook.AlmostDry) condition?.isSnow == true else forecast.isSnowAt(rain.begins ?: now),
                // The first one is the weather of now, as in the large numbers beside it.
                hours = chart.mapIndexed { index, hour ->
                    WidgetHour(hour, if (index == 0) condition else conditions[hour.time], forecast.isDayAt(maxOf(hour.time, now), current))
                },
                days = forecast.nextDays(now, DAYS),
                rainIsNear = forecast.rainIsNear(now),
                changesAt = listOf(
                    chart.first().time + Duration.ofHours(1),
                    forecast.fetchedAt + if (state == WidgetState.Fresh) DataAge.STALE_AFTER else DataAge.EXPIRED_AFTER,
                ).min(),
            )
        }

        /** Whether the sun is up, or should be when nobody knows. */
        private fun Forecast.isDayAt(time: Instant, current: CurrentConditions?): Boolean = sunIsUpAt(time) ?: current?.isDay ?: (time.atZone(zone).hour in 7..19)

        /** More than fit into a usual widget. */
        const val HOURS = 12
        const val DAYS = 5
    }
}
