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
import io.github.handsomevictor.weather.ui.components.describePrecipitation
import io.github.handsomevictor.weather.ui.components.formatPrecipitation
import io.github.handsomevictor.weather.ui.components.shortDate
import io.github.handsomevictor.weather.ui.components.textLocale
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue

/**
 * The texts of the globe page, in the language of [resources]. The times are those of the [phone], because the globe has all time
 * zones.
 */
internal class GlobeTexts(private val resources: Resources, val phone: ZoneId = ZoneId.systemDefault()) {
    private val locale = resources.textLocale
    private val dayAndClock = DateTimeFormatter.ofPattern("${DateFormat.getBestDateTimePattern(locale, "MMMd")} HH:mm", locale)

    /** "Dec 25", also when that is today: a forecast of the globe can be an old one. */
    fun day(time: Instant): String = resources.shortDate(time.atZone(phone).toLocalDate())

    /** "Dec 25 15:00". The precipitation is the sum of three hours: "Dec 25 15:00–18:00". */
    fun time(pictures: GlobePictures, step: Int, layer: GlobeLayer): String {
        val start = pictures.frames[step].valid
        val clock = CLOCK.format(start.atZone(phone))
        return when (layer) {
            GlobeLayer.Temperature -> resources.getString(R.string.globe_time_at, day(start), clock)
            GlobeLayer.Precipitation ->
                resources.getString(R.string.globe_time_between, day(start), clock, CLOCK.format((start + INTERVAL).atZone(phone)))
        }
    }

    /** Where the pictures come from, and how often there are new ones. */
    val source: String = resources.getString(R.string.globe_source)

    /** When this forecast begins: "This forecast: Dec 25 13:00". */
    fun run(forecast: GlobeForecast): String =
        resources.getString(R.string.globe_run, day(forecast.run), CLOCK.format(forecast.run.atZone(phone)))

    /** What is wrong with the pictures that are on the screen. Null when they are fine. */
    fun hint(state: GlobeState, lack: Lack?): String? = when {
        state.forecast == null -> null
        // Without a word, a globe without colours would mean that there is no rain in the whole world.
        lack == Lack.Loading -> resources.getString(R.string.globe_picture_loading)
        lack == Lack.Offline -> resources.getString(R.string.globe_picture_offline)
        lack == Lack.Failed -> resources.getString(R.string.globe_picture_missing)
        lack == Lack.NotAsked -> resources.getString(R.string.globe_picture_not_asked)
        // Before the age: whether there is a newer one, only the source knows.
        state.problem != null -> resources.getString(state.problem.beforeSavedForecast)
        lack == Lack.NotNow -> resources.getString(R.string.globe_picture_not_now)
        state.forecast.isOld(state.now) ->
            resources.getString(R.string.globe_old, dayAndClock.format(state.forecast.generatedAt.atZone(phone)))
        else -> null
    }

    /** What stands beside the button for an update. Something that is wrong matters more than that this is the newest forecast. */
    fun update(update: GlobeUpdate, hint: String?): String = when {
        update == GlobeUpdate.Running -> resources.getString(R.string.globe_update_running)
        hint != null -> hint
        update == GlobeUpdate.Newest -> resources.getString(R.string.globe_update_newest)
        else -> resources.getString(R.string.globe_update_off)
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

/** Why there is no newer forecast than the saved one. */
@get:StringRes
private val FailureReason.beforeSavedForecast: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.globe_offline
        FailureReason.Unreachable -> R.string.globe_unreachable
        FailureReason.Paused -> R.string.globe_paused
        FailureReason.SourceError, FailureReason.UnreadableAnswer -> R.string.globe_source_error
    }

/** Why there is no weather on the globe at all. */
@get:StringRes
internal val FailureReason.onEmptyGlobe: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.globe_problem_no_connection
        FailureReason.Paused -> R.string.problem_paused
        else -> R.string.globe_problem_source
    }
