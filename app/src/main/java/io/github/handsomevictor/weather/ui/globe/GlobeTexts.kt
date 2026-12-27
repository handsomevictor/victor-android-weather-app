package io.github.handsomevictor.weather.ui.globe

import android.content.res.Resources
import android.icu.text.NumberFormat
import android.text.format.DateFormat
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.ui.components.dayName
import io.github.handsomevictor.weather.ui.components.describePrecipitation
import io.github.handsomevictor.weather.ui.components.formatPrecipitation
import io.github.handsomevictor.weather.ui.components.textLocale
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

/**
 * The texts of the globe page, in the language of [resources]. The times are those of the [phone], because the globe has all time
 * zones.
 */
internal class GlobeTexts(private val resources: Resources, val phone: ZoneId = ZoneId.systemDefault()) {
    private val locale = resources.textLocale
    private val dayAndClock = DateTimeFormatter.ofPattern("${DateFormat.getBestDateTimePattern(locale, "MMMd")} HH:mm", locale)

    /** "Today", "Tomorrow" or "Dec 25". */
    fun day(time: Instant, now: Instant): String =
        resources.dayName(time.atZone(phone).toLocalDate(), today = now.atZone(phone).toLocalDate())

    /** "Tomorrow 15:00". The precipitation is the sum of three hours: "Tomorrow 15:00–18:00". */
    fun time(pictures: GlobePictures, step: Int, layer: GlobeLayer, now: Instant): String {
        val start = pictures.frames[step].valid
        val clock = CLOCK.format(start.atZone(phone))
        return when (layer) {
            GlobeLayer.Temperature -> resources.getString(R.string.globe_time_at, day(start, now), clock)
            GlobeLayer.Precipitation ->
                resources.getString(R.string.globe_time_between, day(start, now), clock, CLOCK.format((start + INTERVAL).atZone(phone)))
        }
    }

    /** "ECMWF forecast of 12:00 UTC", with the day when it is not today. */
    fun source(forecast: GlobeForecast, now: Instant): String {
        val run = forecast.run.atOffset(ZoneOffset.UTC)
        val isToday = run.toLocalDate() == now.atOffset(ZoneOffset.UTC).toLocalDate()
        return resources.getString(R.string.globe_source, (if (isToday) CLOCK else dayAndClock).format(run))
    }

    /** What is wrong with the pictures that are on the screen. Null when they are fine. */
    fun hint(state: GlobeState, lack: Lack?): String? = when {
        state.forecast == null -> null
        // Without a word, a globe without colours would mean that there is no rain in the whole world.
        lack == Lack.Loading -> resources.getString(R.string.globe_picture_loading)
        lack == Lack.Offline -> resources.getString(R.string.globe_picture_offline)
        lack == Lack.Failed -> resources.getString(R.string.globe_picture_missing)
        state.problem == FailureReason.NoConnection -> resources.getString(R.string.globe_offline)
        state.forecast.isOld(state.now) ->
            resources.getString(R.string.globe_old, dayAndClock.format(state.forecast.generatedAt.atZone(phone)))
        state.problem != null -> resources.getString(R.string.globe_not_refreshed)
        else -> null
    }

    /** "48.86° N, 2.29° E" */
    fun coordinates(point: GeoPoint, digits: Int): String {
        fun part(value: Double, @StringRes positive: Int, @StringRes negative: Int): String {
            val number = number(value.absoluteValue, digits, digits)
            // Nobody says "0.0° W" to the equator.
            val isNegative = value < 0 && number != number(0.0, digits, digits)
            return resources.getString(if (isNegative) negative else positive, number)
        }
        return resources.getString(
            R.string.globe_coordinates,
            part(point.latitude, R.string.globe_north, R.string.globe_south),
            part(point.longitude, R.string.globe_east, R.string.globe_west),
        )
    }

    /**
     * "7°" or "1.2 mm over 3 hours".
     *
     * @param isSpoken for a screen reader: "1.2 millimetres over 3 hours".
     */
    fun value(layer: GlobeLayer, value: Double, units: Units, isSpoken: Boolean = false): String = when (layer) {
        GlobeLayer.Temperature -> formatTemperature(value, units.temperature)
        GlobeLayer.Precipitation -> resources.getString(
            R.string.globe_point_amount,
            if (isSpoken) {
                resources.describePrecipitation(value, units.precipitation)
            } else {
                resources.formatPrecipitation(value, units.precipitation)
            },
        )
    }

    private fun number(value: Double, least: Int, most: Int): String = NumberFormat.getInstance(locale).apply {
        minimumFractionDigits = least
        maximumFractionDigits = most
    }.format(value)

    companion object {
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
        private val INTERVAL = Duration.ofHours(3)
    }
}

/** Why there is no weather on the globe at all. */
@get:StringRes
internal val FailureReason.onEmptyGlobe: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.globe_problem_no_connection
        FailureReason.Paused -> R.string.problem_paused
        else -> R.string.globe_problem_source
    }
