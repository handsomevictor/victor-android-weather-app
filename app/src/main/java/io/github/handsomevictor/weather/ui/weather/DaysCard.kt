package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.MultiParagraphIntrinsics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One line for each day, with the names of the columns above. From day 8 on it is paler, and it says that it is only a trend. Where the
 * columns do not fit, every day has a second line that says in words what its numbers are, and the columns need no names.
 */
@Composable
fun DaysCard(card: DaysCard, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodyMedium
    val small = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val names = ColumnNames(
        stringResource(R.string.days_date), stringResource(R.string.days_weather), card.chanceName,
        stringResource(R.string.days_low), stringResource(R.string.days_high),
    )
    val columns = remember(card, names, density, fonts, style, small) { DayColumns(card.days, names, style, small, density, fonts) }
    val drop = painterResource(R.drawable.ic_drop_small)
    val emptyDrop = painterResource(R.drawable.ic_drop_empty_small)
    WeatherCard(card.title, modifier) {
        BoxWithConstraints(Modifier.padding(horizontal = Dimens.cardPadding)) {
            val places = remember(columns, constraints.maxWidth) { columns.placesIn(constraints.maxWidth) }
            Column {
                places.weather?.let { Names(names, places, it) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    card.days.forEachIndexed { index, day ->
                        if (day.isTrend && !card.days[index - 1].isTrend) TrendDivider()
                        Day(day, places, if (day.staysDry) emptyDrop else drop)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendDivider() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.days_trend), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle)
        HorizontalDivider(color = AppTheme.colors.divider)
    }
}

internal data class ColumnNames(val date: String, val weather: String, val chance: String, val low: String, val high: String)

/** From left to right, in pixels. */
internal data class Column(val left: Int, val width: Int) {
    val right: Int get() = left + width
}

/** The columns in a card of one width. Without [weather], it has a line of its own below the others. */
internal data class DayPlaces(val name: Column, val weather: WeatherColumns?, val low: Column, val bar: Column, val high: Column)

internal data class WeatherColumns(val condition: Column, val chance: Column)

/**
 * The widest text of each column, so that the columns of all rows line up. Measured without layout,
 * and the same for every width of the screen.
 */
internal class DayColumns(
    days: List<DayRow>, names: ColumnNames, style: TextStyle, small: TextStyle, density: Density, fonts: FontFamily.Resolver,
) {
    private val name: Int
    private val condition: Int
    private val chance: Int
    private val low: Int
    private val high: Int

    /** The longest word of a condition. A column must never be narrower. */
    private val word: Int
    private val gap: Int = with(density) { GAP.roundToPx() }
    private val shortestBar: Int = with(density) { SHORTEST_BAR.roundToPx() }
    private val longestBar: Int = with(density) { LONGEST_BAR.roundToPx() }

    init {
        fun widest(texts: List<String>, weight: FontWeight, style: TextStyle) = texts.distinct()
            .maxOf { ceil(MultiParagraphIntrinsics(AnnotatedString(it), style.copy(fontWeight = weight), emptyList(), density, fonts).maxIntrinsicWidth) }.toInt()
        fun column(title: String, weight: FontWeight, text: (DayRow) -> String) =
            max(widest(days.map(text), weight, style), widest(listOf(title), FontWeight.Normal, small))
        name = column(names.date, FontWeight.Medium) { it.name }
        condition = column(names.weather, FontWeight.Normal) { it.condition }
        low = column(names.low, FontWeight.Normal) { it.low }
        high = column(names.high, FontWeight.Medium) { it.high }
        // Not the whole name, only its longest word.
        val drop = with(density) { (DROP.toPx() + BEHIND_DROP.toPx()).roundToInt() }
        chance = max(drop + widest(days.map { it.chance.orEmpty() }, FontWeight.Normal, style), widest(names.chance.split(' '), FontWeight.Normal, small))
        word = max(widest(days.flatMap { it.condition.split(' ') }, FontWeight.Normal, style), widest(listOf(names.weather), FontWeight.Normal, small))
    }

    fun placesIn(width: Int): DayPlaces {
        val nameColumn = Column(0, name)
        val highColumn = Column(width - high, high)
        // What the condition and the bar share when all columns stand side by side.
        val rest = width - name - chance - low - high - 5 * gap
        val weather = if (word > rest - shortestBar) null else {
            val left = Column(nameColumn.right + gap, condition.coerceIn((rest - max(longestBar, rest / 2)).coerceAtLeast(0), rest - shortestBar))
            WeatherColumns(left, Column(left.right + gap, chance))
        }
        val lowColumn = Column((weather?.chance ?: nameColumn).right + gap, low)
        val barLeft = lowColumn.right + gap
        val bar = Column(barLeft, (highColumn.left - gap - barLeft).coerceAtLeast(0))
        return DayPlaces(nameColumn, weather, lowColumn, bar, highColumn)
    }
}

/** Quiet names above the columns. A screen reader does not need them, because it hears whole sentences. */
@Composable
private fun Names(names: ColumnNames, places: DayPlaces, weatherColumns: WeatherColumns) {
    @Composable
    // In two lines, "Chance / of rain" is better than "Chance of / rain".
    fun Name(text: String) = Text(
        text, color = AppTheme.colors.textTertiary, textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall.copy(lineBreak = LineBreak.Heading),
    )
    Layout(
        content = {
            Name(names.date)
            Name(names.weather)
            Name(names.chance)
            Name(names.low)
            Name(names.high)
        },
        modifier = Modifier.semantics { hideFromAccessibility() },
    ) { (dateText, weatherText, chanceText, lowText, highText), constraints ->
        val (date, weather, low, high) = listOf(dateText, weatherText, lowText, highText).map { it.measure(Constraints()) }
        // It is often wider than its numbers. Then it stands above the end of the column before it, or it gets a second line. With a
        // wide gap, because "Weather Chance of rain or snow" would look like one text.
        val room = weatherColumns.chance.right - weatherColumns.condition.left - weather.width - 2 * GAP.roundToPx()
        val chance = chanceText.measure(Constraints(maxWidth = max(room, weatherColumns.chance.width)))
        val height = listOf(date, weather, chance, low, high).maxOf { it.height }
        layout(constraints.maxWidth, height + BELOW_NAMES.roundToPx()) {
            date.place(places.name.left, height - date.height)
            weather.place(weatherColumns.condition.left, height - weather.height)
            // Numbers end at the right end of their column, and so do their names.
            chance.place(weatherColumns.chance.right - chance.width, height - chance.height)
            low.place(places.low.right - low.width, height - low.height)
            high.place(places.high.right - high.width, height - high.height)
        }
    }
}

@Composable
private fun Day(day: DayRow, places: DayPlaces, drop: Painter) {
    val colors = AppTheme.colors
    val style = MaterialTheme.typography.bodyMedium
    val strong = if (day.isTrend) colors.textSecondary else colors.textPrimary
    val weak = if (day.isTrend) colors.textTertiary else colors.textSecondary
    Layout(
        content = {
            Text(day.name, color = strong, style = style, fontWeight = FontWeight.Medium, softWrap = false)
            Text(day.low, color = weak, style = style, textAlign = TextAlign.End, softWrap = false)
            Canvas(Modifier) {
                val radius = CornerRadius(size.height / 2)
                // Without the line behind it, a trend looks lighter and still has enough contrast.
                if (!day.isTrend) drawRoundRect(colors.divider, cornerRadius = radius)
                if (day.from != null && day.to != null) {
                    // Also a day with one temperature has a visible dot.
                    val width = max(size.height, (day.to - day.from) * size.width)
                    val left = (day.from * size.width).coerceAtMost(size.width - width)
                    drawRoundRect(if (day.isTrend) colors.temperatureTrend else colors.temperature, Offset(left, 0f), Size(width, size.height), radius)
                }
            }
            Text(day.high, color = strong, style = style, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, softWrap = false)
            if (places.weather == null) {
                WholeWords(day.conditionAndChance, color = weak, style = style)
            } else {
                Text(day.condition, color = weak, style = style)
                if (day.chance != null) {
                    // The same as in the widget: a row of blue drops would look like rain.
                    val dropColor = if (day.staysDry) weak else colors.rain
                    Text(
                        day.chance, Modifier.drawBehind { drawDrop(drop, dropColor) },
                        color = weak, style = style, textAlign = TextAlign.End, softWrap = false,
                    )
                }
            }
        },
        // Read as one sentence, not as six pieces.
        modifier = Modifier.clearAndSetSemantics { contentDescription = day.description },
    ) { texts, constraints ->
        val width = constraints.maxWidth
        val name = texts[0].measure(Constraints.fixedWidth(places.name.width))
        val low = texts[1].measure(Constraints.fixedWidth(places.low.width))
        val bar = texts[2].measure(Constraints.fixed(places.bar.width, 4.dp.roundToPx()))
        val high = texts[3].measure(Constraints.fixedWidth(places.high.width))
        if (places.weather != null) {
            val condition = texts[4].measure(Constraints.fixedWidth(places.weather.condition.width))
            val chance = texts.getOrNull(5)?.measure(Constraints.fixedWidth(places.weather.chance.width))
            // All on one line of writing, also when Chinese characters and digits have different heights.
            val line = maxOf(name[FirstBaseline], condition[FirstBaseline], low[FirstBaseline])
            val height = maxOf(line - name[FirstBaseline] + name.height, line - condition[FirstBaseline] + condition.height)
            val numberTop = line - low[FirstBaseline]
            layout(width, height) {
                name.place(places.name.left, line - name[FirstBaseline])
                condition.place(places.weather.condition.left, line - condition[FirstBaseline])
                chance?.place(places.weather.chance.left, line - chance[FirstBaseline])
                low.place(places.low.left, numberTop)
                bar.place(places.bar.left, numberTop + (low.height - bar.height) / 2)
                high.place(places.high.left, numberTop)
            }
        } else {
            // Large text on a small screen: the weather gets its own line, and the probability its name.
            val weather = texts[4].measure(Constraints.fixedWidth(width))
            val numberTop = (name[FirstBaseline] - low[FirstBaseline]).coerceAtLeast(0)
            layout(width, name.height + weather.height) {
                name.place(places.name.left, 0)
                low.place(places.low.left, numberTop)
                bar.place(places.bar.left, numberTop + (low.height - bar.height) / 2)
                high.place(places.high.left, numberTop)
                weather.place(0, name.height)
            }
        }
    }
}

/** At the left end of the column, so that the drops of all days stand below each other. */
private fun DrawScope.drawDrop(drop: Painter, color: Color) {
    val side = DROP.toPx()
    translate(top = (size.height - side) / 2) { with(drop) { draw(Size(side, side), colorFilter = ColorFilter.tint(color)) } }
}

private val GAP = 8.dp
private val DROP = 10.sp
private val BEHIND_DROP = 2.dp
private val BELOW_NAMES = 6.dp
private val LONGEST_BAR = 110.dp
private val SHORTEST_BAR = 44.dp
