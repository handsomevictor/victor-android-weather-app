package io.github.handsomevictor.weather.domain

import java.time.Duration
import java.time.Instant

/** How old the forecast is. Decides how a widget shows it. */
enum class DataAge {
    Fresh,

    /** 3 to 12 hours: still shown, but grey. */
    Stale,

    /** Not shown any more. */
    Expired,
    ;

    companion object {
        fun of(fetchedAt: Instant, now: Instant): DataAge = when {
            now < fetchedAt + STALE_AFTER -> Fresh
            now < fetchedAt + EXPIRED_AFTER -> Stale
            else -> Expired
        }

        val STALE_AFTER: Duration = Duration.ofHours(3)
        val EXPIRED_AFTER: Duration = Duration.ofHours(12)
    }
}

/**
 * The temperature at this moment. A current value that was loaded long ago is not current any more.
 * Then the forecast for this moment is closer to the truth.
 */
fun Forecast.temperatureAt(now: Instant, current: CurrentConditions?): Double? =
    current?.ifCurrent(now)?.temperature ?: hourlyTemperatureAt(now)

/**
 * How much warmer it is than at the same time yesterday. Both values come from the forecast, because a
 * station and a model can differ by a degree at the same moment.
 */
fun Forecast.changeSinceYesterday(now: Instant): Double? {
    val today = hourlyTemperatureAt(now) ?: return null
    return today - (hourlyTemperatureAt(now - DAY) ?: return null)
}

/** The current values, or null when they were loaded too long ago to be current. */
fun CurrentConditions.ifCurrent(now: Instant): CurrentConditions? = takeIf { Duration.between(it.time, now).abs() <= CURRENT_FOR }

/** The hour in which [now] lies. */
fun Forecast.hourAt(now: Instant): HourForecast? = hours.lastOrNull { it.time <= now }?.takeIf { now < it.time + HOUR }

private fun Forecast.hourlyTemperatureAt(now: Instant): Double? {
    val before = hours.lastOrNull { it.time <= now && it.temperature != null }?.takeIf { now < it.time + HOUR } ?: return null
    val after = hours.firstOrNull { it.time == before.time + HOUR }?.temperature ?: return before.temperature
    val part = Duration.between(before.time, now).toMillis().toDouble() / HOUR.toMillis()
    return before.temperature!! + (after - before.temperature) * part
}

/**
 * This hour and the ones after it, for the chart. The first one gets [temperatureNow], so that the
 * chart starts with the same number as the large one next to it.
 */
fun Forecast.chartHours(now: Instant, temperatureNow: Double?, count: Int = CHART_HOURS): List<ChartHour> {
    val first = hours.firstOrNull() ?: return emptyList()
    // Hours do not start at the full hour of UTC everywhere, for example in India.
    val start = first.time + HOUR.multipliedBy(Math.floorDiv(Duration.between(first.time, now).seconds, HOUR.seconds))
    val byTime = hours.associateBy { it.time }
    return List(count) { index ->
        val time = start.plus(HOUR.multipliedBy(index.toLong()))
        val hour = byTime[time]
        val temperature = if (index == 0 && temperatureNow != null) temperatureNow else hour?.temperature
        ChartHour(time, temperature, hour?.precipitationProbability, canSnow(hour?.weatherCode, hour?.temperature))
    }.dropLastWhile { it.temperature == null && it.probability == null }
}

/** Whether "chance of rain" would not be the whole truth on that day. */
val DayForecast.canSnow: Boolean get() = canSnow(weatherCode, minTemperature)

private fun canSnow(weatherCode: Int?, temperature: Double?): Boolean =
    WeatherCondition.of(weatherCode)?.isSnow == true || temperature != null && temperature < SNOW_BELOW

/** True when rain is likely within two hours. The widgets are then refreshed more often. */
fun Forecast.rainIsNear(now: Instant): Boolean =
    hours.any { it.time > now - HOUR && it.time < now + NEAR && (it.precipitationProbability ?: 0) >= LIKELY }

/**
 * Whether the sun is up at the place. Null when that is not known. Close to the polar circle it can set after midnight. That sunset belongs to
 * the day before.
 */
fun Forecast.sunIsUpAt(time: Instant): Boolean? {
    val date = time.atZone(zone).toLocalDate()
    val day = days.firstOrNull { it.date == date } ?: return null
    if (day.sunIsUpAllDay != null) return day.sunIsUpAllDay
    if (day.sunrise == null || day.sunset == null) return null
    return days.any { it.sunrise != null && it.sunset != null && time >= it.sunrise && time < it.sunset }
}

/** The days after today, where the place is. */
fun Forecast.nextDays(now: Instant, count: Int): List<DayForecast> {
    val today = now.atZone(zone).toLocalDate()
    return days.filter { it.date > today }.take(count)
}

/** Today and the days after it, where the place is. */
fun Forecast.daysFromToday(now: Instant): List<DayForecast> {
    val today = now.atZone(zone).toLocalDate()
    return days.filter { it.date >= today }
}

private val HOUR: Duration = Duration.ofHours(1)
private val DAY: Duration = Duration.ofDays(1)
private val NEAR: Duration = Duration.ofHours(2)
private val CURRENT_FOR: Duration = Duration.ofMinutes(90)
private const val LIKELY = 50

/** At about this temperature in Celsius, precipitation is as often snow as rain. */
private const val SNOW_BELOW = 1.0
