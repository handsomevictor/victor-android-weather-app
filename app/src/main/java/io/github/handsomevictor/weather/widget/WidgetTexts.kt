package io.github.handsomevictor.weather.widget

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.HoursGeometry
import io.github.handsomevictor.weather.domain.RainOutlook
import io.github.handsomevictor.weather.domain.canSnow
import io.github.handsomevictor.weather.ui.components.describeWind
import io.github.handsomevictor.weather.ui.components.formatWind
import io.github.handsomevictor.weather.ui.components.label
import io.github.handsomevictor.weather.ui.components.nameOfChance
import io.github.handsomevictor.weather.ui.components.shortDate
import io.github.handsomevictor.weather.ui.components.tinyDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Something small about the weather. An icon or a word says what it is about.
 *
 * @property isImportant rain, what the temperature feels like, and the wind: the others never take their place.
 * @property isRain then its icon has the colour of rain.
 * @property short says the same with less, for a widget that is too narrow for [text].
 * @property spoken for a screen reader.
 */
internal data class Fact(
    val text: String, @param:DrawableRes val icon: Int? = null, val isImportant: Boolean = false, val isRain: Boolean = false, val short: String? = null,
    val spoken: String = text,
) {
    fun shorter(): Fact = short?.let { copy(text = it) } ?: this
}

/** The texts in the row of one of the next days. */
internal class DayTexts(val name: String, val shortName: String, val chance: String?, val staysDry: Boolean, val low: String, val high: String)

/** All texts of a widget apart from the hours, in the language of [resources]. */
internal class WidgetTexts(private val resources: Resources, language: Locale, private val content: WidgetContent, private val units: Units) {
    /** Android writes the date by itself when it speaks the same language. */
    val date: String = DateTimeFormatter.ofPattern(text(R.string.widget_date_pattern), language).format(content.now.atZone(ZoneId.systemDefault()))
    val temperature: String = content.temperature?.format() ?: NO_VALUE

    /** Only together with its weather. */
    val place: String? = content.place?.takeIf { content.state == WidgetState.Fresh || content.state == WidgetState.Stale }

    /** The same for the row of the facts, where nothing else says what it is. */
    fun placeFact(name: String) = Fact(name, R.drawable.ic_place_small, spoken = place ?: name)

    /** The name of the weather. When there is none, that it is loading, or what to do. */
    val condition: String? = when (content.state) {
        WidgetState.Loading -> text(R.string.widget_loading)
        WidgetState.Expired -> text(R.string.widget_tap_to_refresh)
        WidgetState.Fresh, WidgetState.Stale -> content.condition?.let { text(it.label) }
    }
    private val high = content.today?.maxTemperature?.format()
    private val low = content.today?.minTemperature?.format()
    val range: String? = if (high != null && low != null) resources.getString(R.string.widget_range, high, low) else null

    val days: List<DayTexts> by lazy {
        content.days.map { day ->
            DayTexts(
                resources.shortDate(day.date), resources.tinyDate(day.date), day.precipitationProbability?.let(::percent), day.precipitationProbability == 0,
                day.minTemperature?.format() ?: NO_VALUE, day.maxTemperature?.format() ?: NO_VALUE,
            )
        }
    }
    val widestChance: String get() = percent(100)

    /** The most important ones first. This is also the order in which they give way: the last one goes first. See docs/04-widgets.md. */
    val facts: List<Fact> by lazy { listOfNotNull(rain(), feelsLike(), wind(), strongSun(), sunMoves(), humidity(), weakSun()) }

    /** "Now: Paris, Light rain, 6°, high 8°, low 3°", for a screen reader. Without weather, what to do. */
    val spoken: String? = when (content.state) {
        WidgetState.Loading -> null
        WidgetState.Expired -> condition
        WidgetState.Fresh, WidgetState.Stale -> resources.getString(
            R.string.widget_now_spoken,
            listOfNotNull(
                place, condition, temperature,
                high?.let { resources.getString(R.string.widget_high_spoken, it) }, low?.let { resources.getString(R.string.widget_low_spoken, it) },
            ).reduce { all, next -> resources.getString(R.string.days_weather_and_chance_spoken, all, next) },
        )
    }

    private fun percent(value: Int) = resources.getString(R.string.metric_percent, value)
    private fun text(@StringRes id: Int) = resources.getString(id)
    private fun Double.format() = formatTemperature(this, units.temperature)
    private fun clock(time: Instant) = CLOCK.format(time.atZone(content.zone))

    /**
     * Always something, also when it stays dry. Null only when nobody knows anything about rain. Only with times that stay true while nobody
     * draws the widget again.
     */
    private fun rain(): Fact? {
        val snow = content.isSnow
        fun words(@StringRes rainId: Int, @StringRes snowId: Int, vararg values: Any) = resources.getString(if (snow) snowId else rainId, *values)
        val text = when (val rain = content.rain) {
            is RainOutlook.Raining -> when {
                rain.until != null -> words(R.string.widget_rain_until, R.string.widget_snow_until, clock(rain.until))
                rain.lasting -> words(R.string.widget_rain_lasting, R.string.widget_snow_lasting)
                else -> words(R.string.rain_now, R.string.snow_now)
            }
            is RainOutlook.Starts -> words(R.string.widget_rain_from, R.string.widget_snow_from, clock(rain.start))
            is RainOutlook.OnAndOff -> words(R.string.widget_rain_on_and_off, R.string.widget_snow_on_and_off, clock(rain.start))
            is RainOutlook.Possible -> return chance(rain.probability)
            RainOutlook.AlmostDry -> return dry(words(R.string.widget_rain_almost_none, R.string.widget_snow_almost_none))
            // A chance of 25 % is not worth a warning. But below a bar with this number, nothing may promise a dry day.
            RainOutlook.Dry -> return highestChance?.takeIf { it >= HoursGeometry.NOTABLE }?.let(::chance) ?: dry(text(R.string.widget_dry))
            RainOutlook.Unknown -> return highestChance?.let(::chance)
        }
        val short = (content.rain as? RainOutlook.OnAndOff)?.let { words(R.string.widget_rain_from, R.string.widget_snow_from, clock(it.start)) }
        return Fact(text, if (snow) R.drawable.ic_snow_small else R.drawable.ic_drop_small, isImportant = true, isRain = true, short = short)
    }

    /** In the hours that a usual widget shows. */
    private val highestChance = content.hours.take(OUTLOOK_HOURS).mapNotNull { it.hour.probability }.maxOrNull()

    private fun chance(probability: Int): Fact {
        val canSnow = content.hours.any { it.hour.canSnow && (it.hour.probability ?: 0) > 0 }
        val text = resources.getString(R.string.chance_value, text(nameOfChance(canSnow)), probability)
        val short = resources.getString(if (canSnow) R.string.widget_chance_rain_or_snow_short else R.string.widget_chance_rain_short, probability)
        return Fact(text, R.drawable.ic_drop_small, isImportant = true, isRain = true, short = short)
    }

    private fun dry(text: String) = Fact(text, R.drawable.ic_drop_empty_small, isImportant = true)

    private fun feelsLike() = content.feelsLike?.let { Fact(resources.getString(R.string.weather_feels_like, it.format()), isImportant = true) }

    private fun wind() = content.windSpeed?.let {
        val spoken = resources.getString(R.string.widget_wind_spoken, resources.describeWind(it, units.wind))
        Fact(resources.formatWind(it, units.wind), R.drawable.ic_wind_small, isImportant = true, spoken = spoken)
    }

    private fun humidity() = content.humidity?.let { Fact(resources.getString(R.string.widget_humidity, it)) }

    private fun uvIndex(): Int? = content.today?.takeIf { content.isDay }?.uvIndex?.roundToInt()
    private fun strongSun() = uvIndex()?.takeIf { it >= HIGH_UV }?.let { Fact(resources.getString(R.string.widget_uv, it)) }
    private fun weakSun() = uvIndex()?.takeIf { it in 1 until HIGH_UV }?.let { Fact(resources.getString(R.string.widget_uv, it)) }

    /**
     * The next time that the sun rises or sets. Not for a place with another time: in the time of the phone, the sun of Tokyo sets in the
     * morning, and in the time of the place, the text would not fit to the clock beside it.
     */
    private fun sunMoves(): Fact? {
        if (content.isElsewhere) return null
        val days = listOfNotNull(content.today) + content.days
        val rise = days.firstNotNullOfOrNull { day -> day.sunrise?.takeIf { it > content.now } }
        val set = days.firstNotNullOfOrNull { day -> day.sunset?.takeIf { it > content.now } }
        return when {
            set != null && (rise == null || set < rise) -> Fact(resources.getString(R.string.widget_sunset, clock(set)), R.drawable.ic_sun_small)
            rise != null -> Fact(resources.getString(R.string.widget_sunrise, clock(rise)), R.drawable.ic_sun_small)
            else -> null
        }
    }

    companion object {
        const val NO_VALUE = "--"

        /** From here on, the World Health Organization recommends to protect oneself. */
        private const val HIGH_UV = 3

        /** The outlook speaks about as many hours, see [RainOutlook]. */
        private const val OUTLOOK_HOURS = 8
        private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    }
}
