package io.github.handsomevictor.weather.ui.alerts

import android.content.res.Resources
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.OtherDanger
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.partsAtItsLevel
import io.github.handsomevictor.weather.ui.components.shortDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@get:StringRes
val AlertLevel.label: Int
    get() = when (this) {
        AlertLevel.Yellow -> R.string.alert_yellow
        AlertLevel.Orange -> R.string.alert_orange
        AlertLevel.Red -> R.string.alert_red
    }

@get:StringRes
val Phenomenon.label: Int
    get() = when (this) {
        Phenomenon.Wind -> R.string.phenomenon_wind
        Phenomenon.Rain -> R.string.phenomenon_rain
        Phenomenon.Thunderstorm -> R.string.phenomenon_thunderstorm
        Phenomenon.Flood -> R.string.phenomenon_flood
        Phenomenon.SnowIce -> R.string.phenomenon_snow_ice
        Phenomenon.Heat -> R.string.phenomenon_heat
        Phenomenon.Cold -> R.string.phenomenon_cold
        Phenomenon.Avalanche -> R.string.phenomenon_avalanche
        Phenomenon.Waves -> R.string.phenomenon_waves
        Phenomenon.Fog -> R.string.phenomenon_fog
        Phenomenon.ForestFire -> R.string.phenomenon_forest_fire
        Phenomenon.TropicalStorm -> R.string.phenomenon_tropical_storm
        Phenomenon.Tornado -> R.string.phenomenon_tornado
        Phenomenon.Hail -> R.string.phenomenon_hail
        Phenomenon.Dust -> R.string.phenomenon_dust
        Phenomenon.AirQuality -> R.string.phenomenon_air_quality
        Phenomenon.Drought -> R.string.phenomenon_drought
        Phenomenon.Other -> R.string.phenomenon_other
    }

@get:StringRes
private val OtherDanger.label: Int
    get() = when (this) {
        OtherDanger.Tsunami -> R.string.danger_tsunami
        OtherDanger.Volcano -> R.string.danger_volcano
        OtherDanger.Landslide -> R.string.danger_landslide
        OtherDanger.LowWater -> R.string.danger_low_water
        OtherDanger.RiverLevel -> R.string.danger_river_level
        OtherDanger.DryAir -> R.string.danger_dry_air
        OtherDanger.Sun -> R.string.danger_sun
        OtherDanger.Visibility -> R.string.danger_visibility
        OtherDanger.Thaw -> R.string.danger_thaw
        OtherDanger.Livestock -> R.string.danger_livestock
        OtherDanger.Hiking -> R.string.danger_hiking
        OtherDanger.Traffic -> R.string.danger_traffic
        OtherDanger.SmallBoats -> R.string.danger_small_boats
        OtherDanger.Sea -> R.string.danger_sea
        OtherDanger.SevereWeather -> R.string.danger_severe_weather
        OtherDanger.SpecialWeather -> R.string.danger_special_weather
        OtherDanger.Unnamed -> R.string.phenomenon_other
    }

/** In the language of the app when the issuer has written one, otherwise as it was written. */
fun Resources.officialText(alert: Alert): OfficialText? = alert.textIn(getString(R.string.widget_language))

/**
 * What it is about. For something without a name of its own, what the issuer calls it. When the issuer does not write in the language of the
 * app, the app has names for the usual ones, see [OtherDanger]. A name that the app does not know stays as it is: better in another
 * language than not at all.
 */
fun Resources.phenomenon(alert: Alert): String {
    val phenomenon = alert.key.phenomenon
    if (phenomenon != Phenomenon.Other) return getString(phenomenon.label)
    val official = officialText(alert)?.takeUnless { it.event.isNullOrBlank() } ?: return getString(phenomenon.label)
    if (official.language.startsWith(getString(R.string.widget_language), ignoreCase = true)) return official.event.orEmpty()
    // The English name is often clearer than the one in the language of the country.
    val known = (listOf(official) + alert.texts).firstNotNullOfOrNull { OtherDanger.of(it.event.orEmpty()) }
    return known?.let { getString(it.label) } ?: official.event.orEmpty()
}

/** "Orange alert · Strong wind" */
fun Resources.alertTitle(alert: Alert): String {
    val title = getString(R.string.alert_title, getString(alert.level.label), phenomenon(alert))
    return if (alert.isTest) getString(R.string.alert_title_test, title) else title
}

/**
 * The time of the level in [alertTitle], not of the whole alert: "until Dec 24 06:00", or "Dec 24 06:00 – 18:00" when that level has
 * not begun. When it comes back after a pause: "until Dec 24 06:00, again from Dec 25 12:00". The page of the alert has the lower levels before
 * and after it. In the time of the place. Without an end that nobody has said.
 */
fun Resources.alertTime(alert: Alert, now: Instant, zone: ZoneId): String {
    val parts = alert.partsAtItsLevel(now)
    val (start, end) = parts.first()
    val today = now.atZone(zone).toLocalDate()
    // One of the ends is not known, and nobody can say any more which one.
    if (!alert.isEndKnown) {
        return if (start > now) getString(R.string.alert_from, moment(start.atZone(zone), today)) else getString(R.string.alert_no_end)
    }
    val first = if (start > now) timeSpan(start, end, now, zone) else getString(R.string.alert_until, moment(end.atZone(zone), today))
    val next = parts.getOrNull(1) ?: return first
    return getString(R.string.alert_again, first, moment(next.start.atZone(zone), today))
}

/** The time, and at the end whether nobody promises that the alert comes in time: "until Dec 24 06:00 · Best effort". */
fun Resources.alertTimeAndNote(alert: Alert, now: Instant, zone: ZoneId): String {
    val time = alertTime(alert, now, zone)
    return if (alert.isBestEffort) getString(R.string.alert_time_and_note, time, getString(R.string.alert_best_effort)) else time
}

/** "Dec 24 06:00 – 18:00", or "from Dec 24 06:00" for the last part of an alert without an end. */
fun Resources.periodTime(alert: Alert, start: Instant, end: Instant, now: Instant, zone: ZoneId): String =
    if (alert.isEndKnown || end < alert.end) {
        timeSpan(start, end, now, zone)
    } else {
        getString(R.string.alert_from, moment(start.atZone(zone), now.atZone(zone).toLocalDate()))
    }

/** "Dec 24 06:00 – 18:00". The second day is only there when it is another one. */
private fun Resources.timeSpan(start: Instant, end: Instant, now: Instant, zone: ZoneId): String {
    val first = start.atZone(zone)
    return getString(R.string.alert_from_to, moment(first, now.atZone(zone).toLocalDate()), moment(end.atZone(zone), first.toLocalDate()))
}

/** "06:00", or "Dec 24 06:00" on another day. Not "tomorrow": a notification stays as it is, and after midnight that would be wrong. */
fun Resources.moment(time: ZonedDateTime, today: LocalDate): String {
    val clock = CLOCK.format(time)
    val date = time.toLocalDate()
    return if (date == today) clock else getString(R.string.day_and_time, shortDate(date), clock)
}

fun Resources.names(places: List<Place>): String =
    places.map { name(it) }.distinct().joinToString(getString(R.string.alert_places_separator))

/** The current location can be without a name, when the phone cannot find one. */
fun Resources.name(place: Place): String = place.name.ifEmpty { getString(R.string.place_current) }

val Place.zone: ZoneId get() = ZoneId.of(timezone)

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
