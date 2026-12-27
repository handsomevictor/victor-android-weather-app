package io.github.handsomevictor.weather.domain

import java.time.Duration
import java.time.Instant

/** What to say about rain in the next hours. The words are in ui/components/RainSentence.kt. */
sealed interface RainOutlook {
    /**
     * It rains now. Without [until], the rain is either [lasting] or its end is not known. After a dry
     * break it rains [again].
     */
    data class Raining(val until: Instant?, val lasting: Boolean = false, val again: Instant? = null) : RainOutlook

    /** It will start at [start]. [duration] is null when the end is not in sight. */
    data class Starts(val start: Instant, val duration: Duration?) : RainOutlook

    /** Several showers with dry breaks. */
    data class OnAndOff(val start: Instant, val end: Instant) : RainOutlook

    /** No rain in the forecast, but the probability is not low. */
    data class Possible(val probability: Int) : RainOutlook

    /** The weather of now is called rain or snow, but it is, and stays, too little to notice. */
    data object AlmostDry : RainOutlook

    data object Dry : RainOutlook

    /** No data. */
    data object Unknown : RainOutlook
}

/** When the rain begins that this speaks about. Null when it rains now, or not at all. */
val RainOutlook.begins: Instant?
    get() = when (this) {
        is RainOutlook.Starts -> start
        is RainOutlook.OnAndOff -> start
        else -> null
    }

/**
 * Finds the wet periods in the next [WINDOW].
 *
 * @param conditionNow what the page calls the weather of now. The sentence stands right below it, so it must not deny that.
 * @param rainMeasured a weather station close by measures rain at this moment. It wins over the forecast.
 */
fun rainOutlook(
    now: Instant,
    forecast: Forecast,
    rainMeasured: Boolean = false,
    conditionNow: WeatherCondition? = null,
): RainOutlook {
    val slots = precipitationSlots(now, forecast)
    if (slots.isEmpty()) return if (rainMeasured) RainOutlook.Raining(null) else RainOutlook.Unknown
    val dataEnd = slots.last().end
    val windowEnd = now + WINDOW

    val rains = mutableListOf<Slot>()
    for (slot in slots.filter { it.wet }) {
        val last = rains.lastOrNull()
        // A short dry break belongs to the same rain.
        if (last != null && Duration.between(last.end, slot.start) <= SHORT_BREAK) {
            rains[rains.lastIndex] = last.copy(end = slot.end, amount = last.amount + slot.amount)
        } else {
            rains += slot
        }
    }
    val showers = mutableListOf<Slot>()
    // A single drop is not worth an umbrella, and the chart shows nothing there.
    for (rain in rains.filter { it.amount >= WET_HOUR_MM }) {
        val end = forecast.likelyEndOf(rain)
        val last = showers.lastOrNull()
        if (last != null && Duration.between(last.end, rain.start) <= SHORT_BREAK) {
            showers[showers.lastIndex] = last.copy(end = maxOf(last.end, end))
        } else {
            showers += rain.copy(end = end)
        }
    }
    val next = showers.firstOrNull { it.start < windowEnd }
    val endOfNext = next?.end?.takeIf { it < dataEnd }

    if (next != null && next.start <= if (rainMeasured) now + SHORT_BREAK else now) {
        return RainOutlook.Raining(endOfNext, lasting = endOfNext == null, again = showers.getOrNull(1)?.start?.takeIf { it < windowEnd })
    }
    if (rainMeasured) return RainOutlook.Raining(null)
    if (next == null) {
        // The chart below the sentence has the same hours, so both name the same number.
        val probability = forecast.chartHours(now, temperatureNow = null).maxOfOrNull { it.probability ?: 0 } ?: 0
        return when {
            probability >= NOTABLE_PROBABILITY -> RainOutlook.Possible(probability)
            conditionNow?.isWet == true -> RainOutlook.AlmostDry
            else -> RainOutlook.Dry
        }
    }
    val inWindow = showers.filter { it.start < windowEnd }
    return if (inWindow.size > 1) {
        RainOutlook.OnAndOff(next.start, inWindow.last().end)
    } else {
        RainOutlook.Starts(next.start, endOfNext?.let { Duration.between(next.start, it) })
    }
}

/**
 * The weather of one hour as [rainOutlook] counts it: a few drops that nobody notices are only clouds. Otherwise there would be drops below a
 * sentence that promises a dry day.
 */
val HourForecast.noticeableCondition: WeatherCondition?
    get() {
        val condition = WeatherCondition.of(weatherCode)
        val isLittle = precipitation != null && precipitation < WET_HOUR_MM && (precipitationProbability ?: 0) < NOTABLE_PROBABILITY
        return if (isLittle && condition in WEAK) WeatherCondition.Overcast else condition
    }

private data class Slot(val start: Instant, val end: Instant, val amount: Double, val wet: Boolean)

/** 15 minute steps where they exist, then whole hours. */
private fun precipitationSlots(now: Instant, forecast: Forecast): List<Slot> {
    val quarters = forecast.quarterHours.map { slot(it.time, QUARTER, it.precipitation ?: 0.0, WET_QUARTER_MM) }
    val quartersEnd = quarters.lastOrNull()?.end ?: Instant.MIN
    val hours = forecast.hours
        .filter { it.precipitation != null && it.time >= quartersEnd }
        .map { slot(it.time, ONE_HOUR, it.precipitation ?: 0.0, WET_HOUR_MM) }
    return (quarters + hours).filter { it.end > now }
}

/**
 * The amounts come from one model and the probabilities from many, and the chart shows the probabilities. So the rain does not end while the
 * next hours are almost certainly wet. The hour in which it ends says nothing: it is wet in any case.
 */
private fun Forecast.likelyEndOf(rain: Slot): Instant {
    var next = hours.firstOrNull { it.time >= rain.end } ?: return rain.end
    if (Duration.between(rain.end, next.time) >= ONE_HOUR) return rain.end
    var end = rain.end
    while ((next.precipitationProbability ?: 0) >= CERTAIN_PROBABILITY) {
        end = next.time + ONE_HOUR
        next = hours.firstOrNull { it.time == end } ?: break
    }
    return end
}

private fun slot(start: Instant, length: Duration, amount: Double, wetFrom: Double) = Slot(start, start + length, amount, wet = amount >= wetFrom)

private val WINDOW: Duration = Duration.ofHours(8)
private val ONE_HOUR: Duration = Duration.ofHours(1)
private val QUARTER: Duration = Duration.ofMinutes(15)
private val SHORT_BREAK: Duration = Duration.ofMinutes(30)

private val WEAK = setOf(WeatherCondition.Drizzle, WeatherCondition.LightRain, WeatherCondition.LightSnow)

/** Less than this is not noticeable: in 15 minutes of a longer rain, and in an hour or a whole shower. */
private const val WET_QUARTER_MM = 0.1
private const val WET_HOUR_MM = 0.2
private const val NOTABLE_PROBABILITY = 40
private const val CERTAIN_PROBABILITY = 75

/** True when the precipitation around [time] is snow. */
fun Forecast.isSnowAt(time: Instant): Boolean =
    WeatherCondition.of(hours.minByOrNull { Duration.between(it.time, time).abs() }?.weatherCode)?.isSnow == true
