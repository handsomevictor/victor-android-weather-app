package io.github.handsomevictor.weather.ui.weather

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.core.formatDifference
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CHART_HOURS
import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.CurrentConditions
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.domain.StationObservation
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.begins
import io.github.handsomevictor.weather.domain.canSnow
import io.github.handsomevictor.weather.domain.changeSinceYesterday
import io.github.handsomevictor.weather.domain.chartHours
import io.github.handsomevictor.weather.domain.daysFromToday
import io.github.handsomevictor.weather.domain.highestBars
import io.github.handsomevictor.weather.domain.hourAt
import io.github.handsomevictor.weather.domain.ifCurrent
import io.github.handsomevictor.weather.domain.isSnowAt
import io.github.handsomevictor.weather.domain.rainOutlook
import io.github.handsomevictor.weather.domain.skyAt
import io.github.handsomevictor.weather.domain.temperatureAt
import io.github.handsomevictor.weather.ui.components.describe
import io.github.handsomevictor.weather.ui.components.hourLabel
import io.github.handsomevictor.weather.ui.components.label
import io.github.handsomevictor.weather.ui.components.nameOfChance
import io.github.handsomevictor.weather.ui.components.otherDayInSentence
import io.github.handsomevictor.weather.ui.components.sentence
import io.github.handsomevictor.weather.ui.components.shortDate
import io.github.handsomevictor.weather.ui.components.textLocale
import io.github.handsomevictor.weather.ui.components.tinyDate
import io.github.handsomevictor.weather.ui.components.widestHourLabel
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * The weather of one place as the page shows it: all texts are made, and all positions that do not
 * depend on the size of the screen. It is made off the main thread, so that drawing it is quick.
 */
@Immutable
data class WeatherPage(
    /** "6°", or a dash when the temperature is not known. */
    val temperature: String,
    /** For the direction in which the digits roll. */
    val degrees: Int?,
    /** "Light rain · High 8°, low 3°" */
    val summary: String?,
    /** "Feels like 3° · 2° colder than yesterday" */
    val comparison: String?,
    /** Which station has measured the temperature. Null when the values come from the forecast model. */
    val station: String?,
    val hours: HoursCard?,
    val days: DaysCard?,
    val metrics: List<Metric>,
    /** What moves behind the page. */
    val sky: Sky,
)

@Immutable
data class HoursCard(
    val rain: RainLine?,
    val hours: List<ChartHour>,
    val numbers: List<String?>,
    /** "90%" above the highest bars, null above the others. */
    val barNumbers: List<String?>,
    val labels: List<HourLabel>,
    /** What the bars are: "Chance of rain". */
    val barName: String,
    /** The widest text that an hour can have, on any day. */
    val widestHour: String,
    val description: String?,
)

@Immutable
data class RainLine(val text: String, @param:DrawableRes val icon: Int, val isWet: Boolean)

/** "14:00", or the date where a day begins. */
@Immutable
data class HourLabel(val text: String, val startsDay: Boolean = false)

@Immutable
data class DaysCard(
    val title: String,
    /** What the percentages are: "Chance of rain". */
    val chanceName: String,
    val days: List<DayRow>,
)

/** @param from where the bar starts, from 0 to 1. Null when a temperature is missing. */
@Immutable
data class DayRow(
    val date: LocalDate,
    /** "Today" or "Dec 27". */
    val name: String,
    val condition: String,
    /** "90%". Its name is above the column. Null when the source has none, as for the last days. */
    val chance: String?,
    /** The chance is 0 %. */
    val staysDry: Boolean,
    /** "Light rain · Chance of rain 90%", where the columns do not fit. */
    val conditionAndChance: String,
    val low: String,
    val high: String,
    val from: Float?,
    val to: Float?,
    val isTrend: Boolean,
    val description: String,
)

@Immutable
data class Metric(@param:StringRes val label: Int, val value: String)

/** The first day that is only a trend, counted from today. */
private const val TREND_FROM = 7
private const val HOURS = 48

/** Null when the forecast is so old that it says nothing about now. */
fun weatherPage(weather: PlaceWeather, now: Instant, units: Units, resources: Resources): WeatherPage? =
    PageTexts(weather, now, units, resources).page()

private class PageTexts(weather: PlaceWeather, private val now: Instant, private val units: Units, private val resources: Resources) {
    private val forecast = weather.forecast
    private val zone = forecast.zone
    private val locale = resources.textLocale
    private val current: CurrentConditions? = weather.current?.conditions?.ifCurrent(now)
    private val station: StationObservation? = weather.current?.station.takeIf { current != null }
    private val rainMeasured = weather.current?.rainMeasured == true
    private val hour = forecast.hourAt(now)
    private val codeNow = current?.weatherCode ?: hour?.weatherCode
    private val days = forecast.daysFromToday(now)
    private val today: DayForecast? = days.firstOrNull()?.takeIf { it.date == now.atZone(zone).toLocalDate() }
    private val spokenDay = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd"), locale)
    private val dash = resources.getString(R.string.weather_no_value)

    fun page(): WeatherPage? {
        val temperature = forecast.temperatureAt(now, current)
        if (temperature == null && days.isEmpty()) return null
        return WeatherPage(
            temperature = temperature?.format() ?: dash,
            degrees = temperature?.let { units.temperature.fromCelsius(it).roundToInt() },
            summary = joined(condition(codeNow), highLow()),
            comparison = joined(
                current?.apparentTemperature?.let { resources.getString(R.string.weather_feels_like, it.format()) },
                forecast.changeSinceYesterday(now)?.let(::comparedToYesterday),
            ),
            station = station?.let {
                resources.getString(R.string.weather_station, it.stationName, String.format(locale, "%.1f", it.distanceKm))
            },
            hours = hours(temperature),
            days = days(),
            metrics = metrics(),
            sky = forecast.skyAt(now, current, rainMeasured, zone),
        )
    }

    private fun highLow(): String? {
        val high = today?.maxTemperature ?: return null
        return resources.getString(R.string.weather_high_low, high.format(), (today.minTemperature ?: return null).format())
    }

    private fun comparedToYesterday(change: Double): String {
        val difference = units.temperature.fromCelsiusDifference(change).roundToInt()
        if (difference == 0) return resources.getString(R.string.weather_same)
        return resources.getString(if (difference > 0) R.string.weather_warmer else R.string.weather_colder, formatDifference(change, units.temperature))
    }

    private fun hours(temperature: Double?): HoursCard? {
        val hours = forecast.chartHours(now, temperature, HOURS)
        if (hours.isEmpty()) return null
        return HoursCard(
            rain = rainLine(),
            hours = hours,
            numbers = hours.map { it.temperature?.format() },
            barNumbers = highestBars(hours).let { highest ->
                hours.mapIndexed { index, hour -> hour.probability?.takeIf { index in highest }?.let { resources.getString(R.string.metric_percent, it) } }
            },
            labels = hours.mapIndexed { index, hour ->
                val time = hour.time.atZone(zone)
                when {
                    index == 0 -> HourLabel(resources.getString(R.string.chart_now))
                    time.toLocalDate() != hours[index - 1].time.atZone(zone).toLocalDate() ->
                        HourLabel(resources.tinyDate(time.toLocalDate()), startsDay = true)
                    else -> HourLabel(resources.hourLabel(time))
                }
            },
            barName = resources.getString(nameOfChance(canSnow = hours.any { it.canSnow && (it.probability ?: 0) > 0 })),
            widestHour = resources.widestHourLabel(),
            description = resources.describe(hours.take(CHART_HOURS), later = hours.drop(CHART_HOURS), zone, units.temperature),
        )
    }

    private fun rainLine(): RainLine? {
        val named = WeatherCondition.of(codeNow)
        val outlook = rainOutlook(now, forecast, rainMeasured, named)
        val snow = if (outlook == RainOutlook.AlmostDry) named?.isSnow == true else forecast.isSnowAt(outlook.begins ?: now)
        val text = outlook.sentence(resources, now, zone, snow) ?: return null
        return RainLine(text, if (snow) R.drawable.ic_weather_snow else R.drawable.ic_drop, isWet = outlook != RainOutlook.Dry && outlook != RainOutlook.AlmostDry)
    }

    private fun days(): DaysCard? {
        if (days.isEmpty()) return null
        val lowest = days.mapNotNull { it.minTemperature }.minOrNull() ?: 0.0
        val highest = days.mapNotNull { it.maxTemperature }.maxOrNull() ?: 0.0
        val range = (highest - lowest).coerceAtLeast(1.0)
        fun part(celsius: Double) = ((celsius - lowest) / range).toFloat().coerceIn(0f, 1f)
        val rows = days.mapIndexed { index, day ->
            val isTrend = index >= TREND_FROM
            val isToday = day == today
            val low = day.minTemperature
            val high = day.maxTemperature
            val spoken = if (isToday) resources.getString(R.string.days_today) else spokenDay.format(day.date)
            val description = resources.describe(day, spoken, units.temperature)
            val condition = condition(day.weatherCode)
            val chance = day.precipitationProbability
            DayRow(
                date = day.date,
                name = if (isToday) resources.getString(R.string.days_today) else resources.shortDate(day.date),
                condition = condition ?: dash,
                chance = chance?.let { resources.getString(R.string.metric_percent, it) },
                staysDry = chance == 0,
                conditionAndChance = both(
                    R.string.days_weather_and_chance, condition,
                    chance?.let { resources.getString(R.string.chance_value, resources.getString(nameOfChance(day.canSnow)), it) },
                ),
                low = low?.format() ?: dash,
                high = high?.format() ?: dash,
                from = if (low != null && high != null) part(low) else null,
                to = if (low != null && high != null) part(high) else null,
                isTrend = isTrend,
                description = if (isTrend) resources.getString(R.string.days_description_trend, description) else description,
            )
        }
        val title = if (rows.any { it.isTrend }) R.string.days_title_trend else R.string.days_title
        return DaysCard(resources.getString(title, rows.size), resources.getString(nameOfChance(canSnow = days.any { it.canSnow && (it.precipitationProbability ?: 0) > 0 })), rows)
    }

    private fun both(@StringRes text: Int, first: String?, second: String?): String =
        if (first != null && second != null) resources.getString(text, first, second) else first ?: second ?: dash

    private fun metrics(): List<Metric> = listOfNotNull(
        current?.windSpeed?.let { Metric(R.string.metric_wind, wind(it, current.windDirection)) },
        current?.humidity?.let { Metric(R.string.metric_humidity, resources.getString(R.string.metric_percent, it)) },
        today?.let(::sun)?.let { Metric(R.string.metric_sun, it) },
        today?.uvIndex?.let { Metric(R.string.metric_uv, resources.getString(R.string.metric_uv_value, it.roundToInt(), resources.getString(uvLevel(it)))) },
        current?.pressure?.let { Metric(R.string.metric_pressure, resources.getString(R.string.metric_pressure_value, it.roundToInt())) },
        hour?.visibility?.let { Metric(R.string.metric_visibility, visibility(it)) },
    )

    private fun wind(kmh: Double, direction: Int?): String {
        val speed = units.wind.fromKmh(kmh).roundToInt()
        val names = resources.getStringArray(R.array.wind_directions)
        // Without wind there is no direction.
        val name = if (direction == null || speed == 0) "" else names[(direction / 45.0).roundToInt() % names.size]
        return resources.getString(R.string.metric_wind_value, speed, resources.getString(units.wind.label), name).trim()
    }

    private fun sun(day: DayForecast): String? = when (day.sunIsUpAllDay) {
        true -> resources.getString(R.string.metric_sun_up)
        false -> resources.getString(R.string.metric_sun_down)
        null -> if (day.sunrise == null || day.sunset == null) {
            null
        } else {
            resources.getString(R.string.metric_sun_value, CLOCK.format(day.sunrise.atZone(zone)), CLOCK.format(day.sunset.atZone(zone)))
        }
    }

    private fun visibility(meters: Double): String = if (meters < 1_000) {
        resources.getString(R.string.metric_meters, (meters / 50).roundToInt() * 50)
    } else {
        resources.getString(R.string.metric_kilometers, (meters / 1_000).roundToInt())
    }

    private fun condition(code: Int?): String? = WeatherCondition.of(code)?.let { resources.getString(it.label) }

    private fun Double.format() = formatTemperature(this, units.temperature)

    private fun joined(vararg parts: String?): String? = parts.filterNotNull().joinToString(" · ").ifEmpty { null }
}

/** The steps of the World Health Organization. */
@StringRes
internal fun uvLevel(index: Double): Int = when (index.roundToInt()) {
    in 0..2 -> R.string.uv_low
    in 3..5 -> R.string.uv_moderate
    in 6..7 -> R.string.uv_high
    in 8..10 -> R.string.uv_very_high
    else -> R.string.uv_extreme
}

@get:StringRes
private val WindUnit.label: Int
    get() = when (this) {
        WindUnit.KilometersPerHour -> R.string.unit_kmh
        WindUnit.MetersPerSecond -> R.string.unit_ms
        WindUnit.MilesPerHour -> R.string.unit_mph
    }

/**
 * "13:05", with the day when that is not the one of [today]: "yesterday 22:17" or "Dec 20 22:17". Only the date when it is long ago.
 *
 * @param zone where the clock hangs.
 */
fun clockTime(time: Instant, zone: ZoneId, today: ZonedDateTime, resources: Resources): String {
    val there = time.atZone(zone)
    val clock = CLOCK.format(there)
    val date = there.toLocalDate()
    if (date == today.toLocalDate()) return clock
    if (Duration.between(time, today).abs() >= Duration.ofDays(6)) return resources.shortDate(date)
    return resources.getString(R.string.day_and_time, resources.otherDayInSentence(date, today.toLocalDate()), clock)
}

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
