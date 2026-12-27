package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.weather.WeatherCard

/** What one month is usually like: the cards of a single place, or several places side by side. @param month from 1 to 12. */
@Composable
internal fun MonthCards(month: Int, page: MonthPage, places: List<PlaceKey>, modifier: @Composable (Int) -> Modifier) {
    val isAlone = !places.isComparison
    Card(R.string.climate_temperature, modifier(0)) {
        page.temperature.sentence?.let { Sentence(Phrase(it)) }
        if (!isAlone) for (place in places) PlaceName(place)
        TemperatureStrips(page.temperature, places)
        Note(stringResource(R.string.climate_strip_note))
    }
    page.facts?.let { facts ->
        facts.rain?.let { rain ->
            Card(R.string.climate_rain, modifier(1)) {
                Sentence(Phrase(rain.sentence))
                RainDots(rain)
                rain.total?.let { Detail(it) }
            }
        }
        if (facts.snow.isNotEmpty()) Facts(R.string.climate_snow, facts.snow, modifier(2))
        if (facts.wind.isNotEmpty()) Facts(R.string.climate_wind, facts.wind, modifier(3))
        if (facts.light.isNotEmpty()) Card(R.string.climate_light, modifier(4)) { for (bar in facts.light) Light(bar) }
    }
    if (page.table.isNotEmpty()) Card(R.string.climate_compare_month, modifier(1)) { ComparisonTable(places, page.table) }
    Card(R.string.climate_day_to_year, modifier(5)) {
        // The days of this year come a moment after the others. Then the card grows slowly. Another month is there at once.
        key(month) { YearRows(page.years, places, Modifier.growing()) }
    }
    if (page.extremes.any { it.isNotEmpty() }) {
        Card(R.string.climate_best_worst, modifier(6)) {
            page.extremes.zip(places) { sentences, place ->
                Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
                    if (!isAlone) PlaceName(place)
                    for (sentence in sentences) Text(sentence, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** A card whose whole content keeps the same distance from its sides. */
@Composable
internal fun Card(title: Int, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    WeatherCard(stringResource(title), modifier) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.cardPadding), Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Modifier.growing(): Modifier =
    if (LocalReduceMotion.current) this else animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())

/** The first sentence is the most important one. */
@Composable
private fun Facts(title: Int, sentences: List<Phrase>, modifier: Modifier) {
    Card(title, modifier) {
        Sentence(sentences.first())
        for (sentence in sentences.drop(1)) Detail(sentence)
    }
}

@Composable
private fun Sentence(phrase: Phrase) = Text(phrase.text, Modifier.spoken(phrase), style = MaterialTheme.typography.titleSmall)

@Composable
private fun Detail(phrase: Phrase) =
    Text(phrase.text, Modifier.spoken(phrase), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)

private fun Modifier.spoken(phrase: Phrase): Modifier =
    if (phrase.spoken == phrase.text) this else semantics { contentDescription = phrase.spoken }

@Composable
internal fun Note(text: String) = Text(text, color = AppTheme.colors.textTertiary, style = MaterialTheme.typography.labelMedium)

/** One dot for each day of the month. The sentence above says the same. */
@Composable
private fun RainDots(rain: RainFacts) {
    val wet = AppTheme.colors.rain
    val dry = AppTheme.colors.divider
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val radius = minOf(size.height / 2, size.width / rain.days * 0.36f)
        val step = (size.width - 2 * radius) / (rain.days - 1)
        repeat(rain.days) { day -> drawCircle(if (day < rain.wetDays) wet else dry, radius, Offset(radius + day * step, size.height / 2)) }
    }
}

/** A part of 24 hours. */
@Composable
private fun Light(bar: LightBar) {
    val colors = AppTheme.colors
    Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(bar.label, Modifier.padding(end = 12.dp), color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
            Text(bar.value.text, Modifier.spoken(bar.value), style = MaterialTheme.typography.bodyMedium)
        }
        PartBar(bar.part, if (bar.isSunshine) colors.temperature else colors.textTertiary)
    }
}

@Composable
private fun PartBar(part: Float, color: Color) {
    val track = AppTheme.colors.divider
    val shown = gliding(part)
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val corner = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = corner)
        val width = shown().coerceIn(0f, 1f) * size.width
        if (width > 0) drawRoundRect(color, size = Size(maxOf(width, size.height), size.height), cornerRadius = corner)
    }
}
