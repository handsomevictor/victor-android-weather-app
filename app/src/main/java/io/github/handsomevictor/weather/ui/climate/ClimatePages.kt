package io.github.handsomevictor.weather.ui.climate

import android.content.res.Resources
import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.climate.AxisRange
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.domain.climate.MONTHS
import io.github.handsomevictor.weather.domain.climate.MonthClimate
import io.github.handsomevictor.weather.domain.climate.MonthValue
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import io.github.handsomevictor.weather.domain.climate.Spread
import io.github.handsomevictor.weather.domain.climate.WET_DAY_MM
import io.github.handsomevictor.weather.domain.climate.extremes
import io.github.handsomevictor.weather.domain.climate.temperatureAxis
import java.time.Month
import java.time.YearMonth

/**
 * What the climate page shows below its places, made for all months at once. So another month is there in the
 * next frame. It is made off the main thread.
 */
@Immutable
data class ClimatePages(
    val places: List<PlaceKey>,
    /** From January to December. */
    val months: List<MonthPage>,
    val year: YearPage,
    /** Where the numbers come from, and that they are no forecast. */
    val note: String,
)

/** @param slot which colour and which kind of line the place has. Null for the only place: then the colours say what is shown. */
@Immutable
data class PlaceKey(val name: String, val slot: Int?)

/**
 * Several places were chosen, so every number needs the name of its place. That is also so when only one of them has its
 * data yet: then this list has one place, and below the download of the other one its numbers would look like the ones of that.
 */
internal val List<PlaceKey>.isComparison: Boolean get() = any { it.slot != null }

@Immutable
data class MonthPage(
    val temperature: TemperatureCard,
    /** Only when a single place was chosen. */
    val facts: PlaceFacts?,
    /** The places of a comparison side by side. */
    val table: List<TableRow>,
    val years: YearsCard,
    /** Which years were the best and the worst, for each place. */
    val extremes: List<List<String>>,
)

/** @param axis the same for every month, so that the bars move when the month changes. */
@Immutable
data class TemperatureCard(val sentence: String?, val axis: AxisRange, val ticks: List<String>, val groups: List<StripGroup>)

/** Day or night, with one strip for each place. */
@Immutable
data class StripGroup(val label: String, val strips: List<Strip?>)

/** From P10 to P90, with the median between them. The positions are from 0 to 1 on the axis. */
@Immutable
data class Strip(
    val low: Float,
    val median: Float,
    val high: Float,
    val lowText: String,
    val medianText: String,
    val highText: String,
    val description: String,
)

/** The sentences about a single place. Empty lists and null when there is nothing to say. */
@Immutable
data class PlaceFacts(val rain: RainFacts?, val snow: List<Phrase>, val wind: List<Phrase>, val light: List<LightBar>)

@Immutable
data class RainFacts(val sentence: String, val total: Phrase?, val wetDays: Int, val days: Int)

/** @param part of 24 hours. */
@Immutable
data class LightBar(val label: String, val value: Phrase, val part: Float, val isSunshine: Boolean)

/** One line of a table with a column for each place. */
@Immutable
data class TableRow(val label: String, val values: List<String>, val description: String)

/** Every day of the month in every year. */
@Immutable
data class YearsCard(
    /** So many columns. 29 for a February when a leap year is among the years. */
    val days: Int,
    /** For each place, one row for each year. */
    val places: List<List<YearRow>>,
    /** What the coldest and the warmest colour mean. */
    val coldest: String,
    val warmest: String,
    /** About the years that are not over yet. */
    val notes: List<String>,
)

/** @param days the colour of each day, from 0 for cold to 1 for warm. Null when it is not known. @param rain in mm. */
@Immutable
data class YearRow(val label: String, val days: List<Float?>, val rain: List<Double?>, val description: String)

/** @param places the ones whose history is there, and at least one. */
fun climatePages(places: List<Pair<PlaceKey, PlaceClimate>>, units: Units, resources: Resources): ClimatePages {
    val texts = ClimateTexts(resources, units)
    val (keys, climates) = places.unzip()
    val months = MonthPages(keys, climates, units, texts)
    return ClimatePages(
        places = keys,
        months = List(MONTHS, months::page),
        year = yearPage(keys, climates, units, texts),
        note = note(keys, climates, texts),
    )
}

private fun note(keys: List<PlaceKey>, climates: List<PlaceClimate>, texts: ClimateTexts): String {
    val years = climates.map { texts.years(it.years) }
    var note = texts.get(R.string.climate_note_meaning)
    val isOneOfSeveral = keys.isComparison && keys.size == 1
    val sources = if (years.distinct().size == 1 && !isOneOfSeveral) {
        listOf(texts.get(R.string.climate_note_source, years.first()))
    } else {
        keys.zip(years) { key, its -> texts.get(R.string.climate_note_source_place, key.name, its) }
    }
    for (source in sources.reversed()) note = texts.get(R.string.climate_note, source, note)
    return note
}

private class MonthPages(
    private val keys: List<PlaceKey>,
    private val climates: List<PlaceClimate>,
    private val units: Units,
    private val texts: ClimateTexts,
) {
    private val isComparison = keys.isComparison
    private val temperature = units.temperature
    private val axis = climates.flatMap { it.months }.flatMap { listOfNotNull(it.day, it.night) }
        .flatMap { listOf(it.low, it.high) }.map(temperature::fromCelsius)
        .let { temperatureAxis(it, mostTicks = 5) }
    private val ticks = texts.ticks(axis.ticks).map { "$it°" }

    fun page(index: Int): MonthPage {
        val months = climates.map { it.months[index] }
        return MonthPage(
            temperature = TemperatureCard(
                sentence = if (isComparison) null else temperatureSentence(months.single()),
                axis = axis,
                ticks = ticks,
                groups = listOf(
                    strips(texts.get(R.string.climate_day), months) { it.day },
                    strips(texts.get(R.string.climate_night), months) { it.night },
                ),
            ),
            facts = if (isComparison) null else facts(months.single()),
            table = if (isComparison) table(months) else emptyList(),
            years = years(index + 1),
            extremes = months.map(::extremeYears),
        )
    }

    private fun temperatureSentence(month: MonthClimate): String? {
        return texts.get(R.string.climate_temperature_sentence, range(month.day ?: return null), range(month.night ?: return null))
    }

    /** "2° to 7°", or "about 25°" where all days are the same. */
    private fun range(spread: Spread): String {
        val (low, high) = texts.degrees(spread.low) to texts.degrees(spread.high)
        return if (low == high) texts.get(R.string.climate_about, low) else texts.get(R.string.climate_range, low, high)
    }

    private fun strips(label: String, months: List<MonthClimate>, spread: (MonthClimate) -> Spread?) = StripGroup(
        label,
        months.mapIndexed { place, month ->
            spread(month)?.let {
                val name = if (!isComparison) label else texts.get(R.string.climate_value_of, keys[place].name, label)
                Strip(
                    low = part(it.low), median = part(it.median), high = part(it.high),
                    lowText = texts.degrees(it.low), medianText = texts.degrees(it.median), highText = texts.degrees(it.high),
                    description = texts.get(R.string.climate_strip_description, name, range(it), texts.degrees(it.median)),
                )
            }
        },
    )

    private fun part(celsius: Double) = axis.part(temperature.fromCelsius(celsius))

    private fun facts(month: MonthClimate) = PlaceFacts(
        rain = month.wetDays?.let { days ->
            RainFacts(
                sentence = when {
                    days == 0.0 -> texts.get(R.string.climate_dry)
                    texts.isLessThanADay(days) -> texts.get(R.string.climate_wet_days_few)
                    else -> texts.get(R.string.climate_wet_days, month.length, texts.days(days))
                },
                total = month.precipitation?.let { texts.phrase(R.string.climate_month_total, texts.rain(it), texts.rain(WET_DAY_MM)) },
                wetDays = Math.round(days).toInt(),
                days = month.length,
            )
        },
        snow = if (month.hasSnow) snow(month) else emptyList(),
        wind = listOfNotNull(
            month.gustyDays?.let { gusts(it, MonthClimate.STRONG_GUST_KMH) },
            // Without a gust of 50 km/h there was none of 75 km/h either.
            month.stormyDays.takeIf { (month.gustyDays ?: 0.0) > 0 }?.let { gusts(it, MonthClimate.STORM_GUST_KMH) },
        ),
        light = listOfNotNull(
            month.firstDaylight?.let { light(R.string.climate_first_daylight, texts.daylight(it), it) },
            month.lastDaylight?.let { light(R.string.climate_last_daylight, texts.daylight(it), it) },
            month.sunshine?.let { light(R.string.climate_sunshine, texts.duration(it), it).copy(isSunshine = true) },
        ),
    )

    private fun snow(month: MonthClimate): List<Phrase> {
        val days = month.snowfallDays ?: 0.0
        val median = month.medianSnowDepth ?: 0.0
        val deepest = month.deepestSnow ?: 0.0
        return listOf(
            when {
                days == 0.0 -> texts.phrase(R.string.climate_snowfall_none)
                texts.isLessThanADay(days) -> texts.phrase(R.string.climate_snowfall_few)
                else -> texts.phrase(R.string.climate_snowfall, texts.days(days))
            },
            when {
                !month.snowStays -> texts.phrase(R.string.climate_snow_gone)
                median < MonthClimate.VISIBLE_SNOW_CM -> texts.phrase(R.string.climate_snow_rare, texts.snow(deepest))
                else -> texts.phrase(R.string.climate_snow_depth, texts.snow(median), texts.snow(deepest))
            },
        )
    }

    private val MonthClimate.snowStays: Boolean get() = (deepestSnow ?: 0.0) >= MonthClimate.VISIBLE_SNOW_CM

    private fun gusts(days: Double, speed: Double) = when {
        days == 0.0 -> texts.phrase(R.string.climate_gusts_none, texts.wind(speed))
        texts.isLessThanADay(days) -> texts.phrase(R.string.climate_gusts_few, texts.wind(speed))
        else -> texts.phrase(R.string.climate_gusts, texts.days(days), texts.wind(speed))
    }

    private fun light(label: Int, value: Phrase, seconds: Double) =
        LightBar(texts.get(label), value, (seconds / SECONDS_PER_DAY).toFloat().coerceIn(0f, 1f), isSunshine = false)

    private fun table(months: List<MonthClimate>): List<TableRow> {
        fun row(label: Phrase, value: (MonthClimate) -> Phrase?) = tableRow(label, keys, months.map(value), texts)
        val snowfall = listOf(row(texts.phrase(R.string.climate_row_snowfall)) { month -> month.snowfallDays?.let(texts::dayCount) })
        val snowDepth = listOf(
            row(texts.phrase(R.string.climate_row_snow_median)) { month -> month.medianSnowDepth?.let(texts::snow) },
            row(texts.phrase(R.string.climate_row_snow_deepest)) { month -> month.deepestSnow?.let(texts::snow) },
        )
        return listOf(
            row(texts.phrase(R.string.climate_row_wet_days)) { month -> month.wetDays?.let(texts::dayCount) },
            row(texts.phrase(R.string.climate_row_total)) { month -> month.precipitation?.let(texts::rain) },
        ) + (if (months.any { it.hasSnow }) snowfall else emptyList()) +
            (if (months.any { it.snowStays }) snowDepth else emptyList()) + listOf(
            row(texts.phrase(R.string.climate_row_gusts, texts.wind(MonthClimate.STRONG_GUST_KMH))) { it.gustyDays?.let(texts::dayCount) },
            row(texts.phrase(R.string.climate_row_gusts, texts.wind(MonthClimate.STORM_GUST_KMH))) { it.stormyDays?.let(texts::dayCount) },
            row(texts.phrase(R.string.climate_first_daylight)) { month -> month.firstDaylight?.let(texts::daylight) },
            row(texts.phrase(R.string.climate_last_daylight)) { month -> month.lastDaylight?.let(texts::daylight) },
            row(texts.phrase(R.string.climate_sunshine)) { month -> month.sunshine?.let(texts::duration) },
        )
    }

    private fun years(month: Int): YearsCard {
        val rows = climates.map { climate ->
            val years = climate.years + listOfNotNull(climate.unfinished?.year)
            years.mapNotNull { year -> climate.days[YearMonth.of(year, month)]?.let { YearMonth.of(year, month) to it } }
        }
        val highs = rows.flatten().flatMap { it.second }.mapNotNull { it.maxTemperature }
        // Without this, one degree would look like summer and winter.
        val more = ((SMALLEST_RANGE - ((highs.maxOrNull() ?: 0.0) - (highs.minOrNull() ?: 0.0))) / 2).coerceAtLeast(0.0)
        val coldest = (highs.minOrNull() ?: 0.0) - more
        val warmest = (highs.maxOrNull() ?: 0.0) + more
        return YearsCard(
            days = rows.flatten().maxOfOrNull { it.first.lengthOfMonth() } ?: Month.of(month).minLength(),
            places = rows.map { years ->
                years.map { (which, days) -> yearRow(which, days) { ((it - coldest) / (warmest - coldest)).toFloat() } }
            },
            coldest = texts.degrees(coldest),
            warmest = texts.degrees(warmest),
            notes = climates.zip(rows)
                .mapNotNull { (climate, shown) -> climate.unfinished?.takeIf { its -> shown.any { it.first.year == its.year } } }
                .distinct().map { texts.get(R.string.climate_year_unfinished, it.year, texts.date(it.lastDay)) },
        )
    }

    private fun yearRow(month: YearMonth, days: List<DayClimate>, colour: (Double) -> Float): YearRow {
        val byDay = days.associateBy { it.date.dayOfMonth }
        val all = (1..month.lengthOfMonth()).map { byDay[it] }
        val highs = days.mapNotNull { it.maxTemperature }
        return YearRow(
            label = month.year.toString(),
            days = all.map { day -> day?.maxTemperature?.let(colour) },
            rain = all.map { it?.precipitation },
            description = texts.get(
                R.string.climate_year_description, month.year,
                if (highs.isEmpty()) texts.get(R.string.weather_no_value) else texts.degrees(highs.average()),
                texts.days(days.count { it.isWet }.toDouble()),
            ),
        )
    }

    /** One sentence by temperature and one by rain. */
    private fun extremeYears(month: MonthClimate): List<String> {
        val temperatures = month.single.associate { it.year to it.meanTemperature?.let(temperature::fromCelsius) }
        val byTemperature = extremes(temperatures, step = 0.1)?.let { found ->
            fun shown(years: List<Int>) = texts.exactDegrees(month.single.first { it.year == years.first() }.meanTemperature!!)
            if (found.areEqual) {
                texts.get(R.string.climate_same_temperature, shown(found.lowestYears))
            } else {
                texts.get(
                    R.string.climate_warmest, texts.someYears(found.highestYears), shown(found.highestYears),
                    texts.someYears(found.lowestYears), shown(found.lowestYears),
                )
            }
        }
        val byRain = extremes(month.single.associate { it.year to it.wetDays }, step = 1.0)?.let { found ->
            when {
                found.highest == 0.0 -> texts.get(R.string.climate_same_dry)
                found.areEqual -> texts.get(R.string.climate_same_rain, texts.days(found.lowest))
                else -> texts.get(
                    R.string.climate_driest, texts.someYears(found.lowestYears), texts.days(found.lowest),
                    texts.someYears(found.highestYears), texts.days(found.highest),
                )
            }
        }
        return listOfNotNull(byTemperature, byRain)
    }

    private companion object {
        const val SECONDS_PER_DAY = 86_400
        const val SMALLEST_RANGE = 10.0
    }
}

/** @param values a missing one becomes a dash. */
internal fun tableRow(label: Phrase, keys: List<PlaceKey>, values: List<Phrase?>, texts: ClimateTexts): TableRow {
    val shown = values.map { it ?: texts.phrase(R.string.weather_no_value) }
    val spoken = keys.zip(shown) { key, value ->
        if (!keys.isComparison) value.spoken else texts.get(R.string.climate_value_of, key.name, value.spoken)
    }
    val description = "${label.spoken}: ${spoken.joinToString(texts.get(R.string.climate_list_separator))}"
    return TableRow(label.text, shown.map { it.text }, description)
}

internal fun ClimateTexts.monthValue(value: MonthValue?): Phrase? = value?.let {
    phrase(R.string.climate_value_of, Phrase(shortMonths[it.month.ordinal], months[it.month.ordinal]), exactDegrees(it.value))
}
