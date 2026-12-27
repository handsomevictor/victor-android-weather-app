package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.climate.DayGrid
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme

/** Every day of a month in every year: a row for each year, a coloured field for each day, and dots for rain and snow below it. */
@Composable
internal fun YearRows(card: YearsCard, places: List<PlaceKey>, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val small = MaterialTheme.typography.labelSmall
    val label = MaterialTheme.typography.labelMedium
    val colors = AppTheme.colors
    val climate = climateColors()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        card.places.forEachIndexed { place, rows ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (places.isComparison) PlaceName(places[place])
                BoxWithConstraints {
                    val picture = remember(card, place, maxWidth, density, measurer, small, label) {
                        RowsPicture(rows, card.days, maxWidth.value, density, measurer, small, label)
                    }
                    Canvas(
                        Modifier.size(maxWidth, picture.height.dp)
                            .semantics { contentDescription = rows.joinToString("\n") { it.description } },
                    ) { drawRows(picture, colors, climate) }
                }
            }
        }
        Legend(card)
    }
}

private class RowsPicture(
    val rows: List<YearRow>,
    days: Int,
    val width: Float,
    density: Density,
    measurer: TextMeasurer,
    small: TextStyle,
    label: TextStyle,
) {
    val years: List<TextLayoutResult>
    val grid: DayGrid

    /** 1, 10, 20 and the last day. */
    val dates: List<Pair<Int, TextLayoutResult>>
    val rowHeight: Float
    val height: Float

    init {
        fun measure(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1, density = density)
        years = rows.map { measure(it.label, label) }
        dates = listOf(1, 10, 20, days).map { it to measure(it.toString(), small) }
        val yearWidth = (years.maxOfOrNull { it.size.width } ?: 0) / density.density
        grid = DayGrid(left = yearWidth + YEAR_GAP, right = width, days = days)
        // Large letters need higher rows.
        rowHeight = maxOf(CELL_HEIGHT + DOTS_HEIGHT + ROW_GAP, (years.maxOfOrNull { it.size.height } ?: 0) / density.density)
        height = rows.size * rowHeight + dates.maxOf { it.second.size.height } / density.density
    }

    companion object {
        const val CELL_HEIGHT = 16f
        const val DOTS_HEIGHT = 10f
        private const val ROW_GAP = 6f
        private const val YEAR_GAP = 8f
    }
}

private fun DrawScope.drawRows(picture: RowsPicture, colors: AppColors, climate: ClimateColors) {
    val grid = picture.grid
    picture.rows.forEachIndexed { index, row ->
        val top = index * picture.rowHeight
        scale(density, pivot = Offset.Zero) {
            row.days.forEachIndexed { day, part ->
                val field = Size(grid.cellWidth, RowsPicture.CELL_HEIGHT)
                drawRoundRect(part?.let(climate::day) ?: colors.divider, Offset(grid.x(day + 1), top), field, CornerRadius(FIELD_CORNER))
            }
            row.rain.forEachIndexed { day, rain ->
                val middle = top + RowsPicture.CELL_HEIGHT + RowsPicture.DOTS_HEIGHT / 2
                grid.dotRadius(rain)?.let { drawCircle(colors.rain, it, Offset(grid.middle(day + 1), middle)) }
            }
        }
        val year = picture.years[index]
        drawText(year, colors.textSecondary, Offset(0f, (top + RowsPicture.CELL_HEIGHT / 2).dp.toPx() - year.size.height / 2f))
    }
    for ((day, text) in picture.dates) {
        val x = (grid.middle(day).dp.toPx() - text.size.width / 2f).coerceAtMost(size.width - text.size.width)
        drawText(text, colors.textTertiary, Offset(x, size.height - text.size.height))
    }
}

/** What the colours and the dots mean. */
@Composable
private fun Legend(card: YearsCard) {
    val colors = AppTheme.colors
    val climate = climateColors()
    val style = MaterialTheme.typography.labelMedium
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(card.coldest, color = colors.textSecondary, style = style)
            Canvas(Modifier.size(56.dp, 8.dp)) {
                drawRoundRect(Brush.horizontalGradient(List(9) { climate.day(it / 8f) }), cornerRadius = CornerRadius(4.dp.toPx()))
            }
            Text(card.warmest, color = colors.textSecondary, style = style)
        }
        Text(stringResource(R.string.climate_scale), color = colors.textTertiary, style = style)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(8.dp)) { drawCircle(colors.rain) }
            Text(stringResource(R.string.climate_rain_dots), color = colors.textTertiary, style = style)
        }
    }
    for (note in card.notes) Text(note, color = colors.textTertiary, style = style)
}

private const val FIELD_CORNER = 2f
