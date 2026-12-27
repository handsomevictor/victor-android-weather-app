package io.github.handsomevictor.weather.ui.components

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.RainOutlook
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** One sentence about rain, or snow, in the language of [resources]. Null when there is no data. */
fun RainOutlook.sentence(resources: Resources, now: Instant, zone: ZoneId, snow: Boolean): String? {
    fun text(rainId: Int, snowId: Int, vararg values: Any) = resources.getString(if (snow) snowId else rainId, *values)
    fun clock(time: Instant) = CLOCK.format(time.atZone(zone))
    fun length(duration: Duration) = resources.describe(duration)

    return when (this) {
        is RainOutlook.Raining -> when {
            until != null -> {
                val wait = Duration.between(now, until)
                val stops = if (wait < HOUR) {
                    text(R.string.rain_now_for, R.string.snow_now_for, length(wait))
                } else {
                    text(R.string.rain_now_until, R.string.snow_now_until, clock(until))
                }
                if (again == null) stops else resources.getString(R.string.rain_again, stops, clock(again))
            }
            lasting -> text(R.string.rain_now_lasting, R.string.snow_now_lasting)
            else -> text(R.string.rain_now, R.string.snow_now)
        }
        is RainOutlook.Starts -> {
            val wait = Duration.between(now, start)
            when {
                duration == null -> text(R.string.rain_at_lasting, R.string.snow_at_lasting, clock(start))
                wait < HOUR -> text(R.string.rain_soon, R.string.snow_soon, length(wait), length(duration))
                else -> text(R.string.rain_at, R.string.snow_at, clock(start), length(duration))
            }
        }
        is RainOutlook.OnAndOff -> text(R.string.rain_on_and_off, R.string.snow_on_and_off, clock(start), clock(end))
        is RainOutlook.Possible -> text(R.string.rain_possible, R.string.snow_possible, probability)
        RainOutlook.AlmostDry -> text(R.string.rain_almost_none, R.string.snow_almost_none)
        RainOutlook.Dry -> resources.getString(R.string.rain_none)
        RainOutlook.Unknown -> null
    }
}

/** "20 minutes" or "1.5 hours": steps of 5 minutes, and of half an hour from one hour on. */
private fun Resources.describe(duration: Duration): String {
    val minutes = duration.toMinutes()
    val fives = (minutes / 5.0).roundToInt() * 5
    val measure = if (fives < 60) {
        Measure(fives.coerceAtLeast(5), MeasureUnit.MINUTE)
    } else {
        val halves = (minutes / 30.0).roundToInt()
        Measure(if (halves % 2 == 0) halves / 2 else halves / 2.0, MeasureUnit.HOUR)
    }
    // Android writes "5分钟". Everywhere else in the app there is a space between a number and a Chinese word.
    return MeasureFormat.getInstance(textLocale, MeasureFormat.FormatWidth.WIDE).format(measure).replace(NUMBER_BEFORE_HAN, "$0 ")
}

private val NUMBER_BEFORE_HAN = Regex("""\d(?=\p{IsHan})""")
private val HOUR: Duration = Duration.ofHours(1)
private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
