package io.github.handsomevictor.weather.ui.climate

import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.climate.AxisRange
import io.github.handsomevictor.weather.domain.climate.DAYS_OF_YEAR
import io.github.handsomevictor.weather.domain.climate.MONTHS
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import io.github.handsomevictor.weather.domain.climate.amountAxis
import io.github.handsomevictor.weather.domain.climate.dateOnAxis
import io.github.handsomevictor.weather.domain.climate.meanOrNull
import io.github.handsomevictor.weather.domain.climate.temperatureAxis

/** The whole year at one place, or at several to compare them. */
@Immutable
data class YearPage(val temperature: YearChart, val rain: YearChart, val table: List<TableRow>)

/**
 * A chart from January to December.
 *
 * @param steps the name of everything that the finger can point at: 366 days, or 12 months.
 * @param months what a screen reader says for each month.
 */
@Immutable
data class YearChart(
    val axis: AxisRange,
    val ticks: List<String>,
    val series: List<YearSeries>,
    val steps: List<String>,
    /** What [YearSeries.total] is. */
    val totalLabel: String,
    val description: String,
    val months: List<String>,
)

/** The values of one place in the unit of the user, one for each step. */
@Immutable
data class YearSeries(val values: List<Double?>, val texts: List<String>, val total: String)

internal fun yearPage(keys: List<PlaceKey>, climates: List<PlaceClimate>, units: Units, texts: ClimateTexts) = YearPage(
    temperature = temperatureChart(keys, climates, units, texts),
    rain = rainChart(keys, climates, units, texts),
    table = yearTable(keys, climates, texts),
)

private fun temperatureChart(keys: List<PlaceKey>, climates: List<PlaceClimate>, units: Units, texts: ClimateTexts): YearChart {
    val dash = texts.get(R.string.weather_no_value)
    val dates = List(DAYS_OF_YEAR, ::dateOnAxis)
    val curves = climates.map { it.year.curve }
    val axis = temperatureAxis(curves.flatten().filterNotNull().map(units.temperature::fromCelsius), mostTicks = 6)
    return YearChart(
        axis = axis,
        ticks = texts.ticks(axis.ticks).map { "$it°" },
        series = climates.map { climate ->
            YearSeries(
                values = climate.year.curve.map { it?.let(units.temperature::fromCelsius) },
                texts = climate.year.curve.map { it?.let(texts::exactDegrees) ?: dash },
                total = climate.year.meanTemperature?.let(texts::exactDegrees) ?: dash,
            )
        },
        steps = dates.map(texts::date),
        totalLabel = texts.get(R.string.climate_annual_mean),
        description = keys.zip(curves).mapNotNull { (key, curve) ->
            val known = curve.withIndex().filter { it.value != null }
            val coldest = known.minByOrNull { it.value!! } ?: return@mapNotNull null
            val warmest = known.maxBy { it.value!! }
            texts.get(
                R.string.climate_curve_description, key.name,
                texts.date(dates[coldest.index]), texts.exactDegrees(coldest.value!!),
                texts.date(dates[warmest.index]), texts.exactDegrees(warmest.value!!),
            )
        }.joinToString("\n"),
        months = List(MONTHS) { month ->
            val days = dates.indices.filter { dates[it].monthValue == month + 1 }
            val means = curves.map { curve -> days.mapNotNull(curve::get).meanOrNull() }
            val values = means.map { mean -> mean?.let { Phrase(texts.exactDegrees(it)) } }
            tableRow(Phrase(texts.months[month]), keys, values, texts).description
        },
    )
}

private fun rainChart(keys: List<PlaceKey>, climates: List<PlaceClimate>, units: Units, texts: ClimateTexts): YearChart {
    val dash = texts.get(R.string.weather_no_value)
    val sums = climates.map { it.year.monthlyPrecipitation }
    val smallestTop = units.precipitation.fromMillimeters(SMALLEST_TOP_MM)
    val axis = amountAxis(sums.flatten().filterNotNull().map(units.precipitation::fromMillimeters), smallestTop, mostTicks = 4)
    return YearChart(
        axis = axis,
        ticks = texts.rainTicks(axis.ticks),
        series = climates.map { climate ->
            YearSeries(
                values = climate.year.monthlyPrecipitation.map { it?.let(units.precipitation::fromMillimeters) },
                texts = climate.year.monthlyPrecipitation.map { it?.let(texts::rain)?.text ?: dash },
                total = climate.year.precipitation?.let(texts::rain)?.text ?: dash,
            )
        },
        steps = texts.months,
        totalLabel = texts.get(R.string.climate_annual_total),
        description = keys.zip(climates).mapNotNull { (key, climate) ->
            val total = climate.year.precipitation ?: return@mapNotNull null
            val months = climate.year.monthlyPrecipitation.filterNotNull()
            val (driest, wettest) = months.indexOf(months.min()) to months.indexOf(months.max())
            texts.phrase(
                R.string.climate_bars_description, key.name, texts.rain(total),
                texts.months[driest], texts.rain(months[driest]), texts.months[wettest], texts.rain(months[wettest]),
            ).spoken
        }.joinToString("\n"),
        months = List(MONTHS) { month ->
            tableRow(Phrase(texts.months[month]), keys, sums.map { it[month]?.let(texts::rain) }, texts).description
        },
    )
}

private fun yearTable(keys: List<PlaceKey>, climates: List<PlaceClimate>, texts: ClimateTexts): List<TableRow> {
    val years = climates.map { it.year }
    fun row(label: Int, values: List<Phrase?>) = tableRow(texts.phrase(label), keys, values, texts)
    return listOf(
        row(R.string.climate_row_mean, years.map { year -> year.meanTemperature?.let { Phrase(texts.exactDegrees(it)) } }),
        row(R.string.climate_row_warmest, years.map { texts.monthValue(it.warmest) }),
        row(R.string.climate_row_coldest, years.map { texts.monthValue(it.coldest) }),
        row(R.string.climate_row_year_total, years.map { it.precipitation?.let(texts::rain) }),
        row(R.string.climate_row_year_wet_days, years.map { year -> year.wetDays?.let { Phrase(texts.days(it)) } }),
        row(R.string.climate_row_year_sunshine, years.map { it.sunshine?.let(texts::hours) }),
    )
}

/** In a desert, the axis ends here. */
private const val SMALLEST_TOP_MM = 20.0
