package io.github.handsomevictor.weather.ui.components

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// The app writes dates and not the names of weekdays: with "Thu" everybody has to count first. A weekday only stands beside a date
// (the clock widgets), and in what a screen reader says.

/** "Dec 27" or "12月27日" */
fun Resources.shortDate(date: LocalDate): String = date.format("MMMd", textLocale)

/** "Dec 27" or "12/27", where there is little room. */
fun Resources.tinyDate(date: LocalDate): String = date.format(getString(R.string.date_tiny_skeleton), textLocale)

/**
 * "Today", "Tomorrow", "Yesterday" or the date. Only for a text that is made again when the day changes. A notification or a widget can
 * stay as it is for hours, and would then say something wrong.
 */
fun Resources.dayName(date: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, date)) {
    0L -> getString(R.string.days_today)
    1L -> getString(R.string.day_tomorrow)
    -1L -> getString(R.string.day_yesterday)
    else -> shortDate(date)
}

/** The same for the middle of a sentence: "tomorrow", "yesterday" or the date. */
fun Resources.otherDayInSentence(date: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, date)) {
    1L -> getString(R.string.day_tomorrow_in_sentence)
    -1L -> getString(R.string.day_yesterday_in_sentence)
    else -> shortDate(date)
}

/** What stands below an hour in a chart: "14:00" or "14时". Always with 24 hours. */
fun Resources.hourLabel(time: ZonedDateTime): String {
    // In India the hours of UTC begin at half past.
    val pattern = if (time.minute == 0) getString(R.string.chart_hour_pattern) else "HH:mm"
    return DateTimeFormatter.ofPattern(pattern, textLocale).format(time)
}

/** The widest of all [hourLabel]s: with two digits, also in Chinese. */
fun Resources.widestHourLabel(): String =
    DateTimeFormatter.ofPattern(getString(R.string.chart_hour_pattern), textLocale).format(LocalTime.of(20, 0))

/** Puts [time] into a text. Chinese has a space before a number, but not before a word like "tomorrow". */
fun Resources.withTime(@StringRes text: Int, time: String): String = getString(text, time).replace(SPACE_IN_CHINESE, "")

/** The language of the texts. It is not the first one of the phone when the app does not know that one. */
internal val Resources.textLocale: Locale
    get() {
        val own = Locale.forLanguageTag(getString(R.string.widget_language))
        val locales = configuration.locales
        // With the country, because it decides how a day is written.
        return (0 until locales.size()).map { locales[it] }.firstOrNull { it.language == own.language } ?: own
    }

private fun LocalDate.format(skeleton: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(this)

private val SPACE_IN_CHINESE = Regex("(?<=\\p{IsHan}) (?=\\p{IsHan})")
