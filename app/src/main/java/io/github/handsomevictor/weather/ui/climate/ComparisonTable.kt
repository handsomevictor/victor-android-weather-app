package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.components.PlaceText
import io.github.handsomevictor.weather.ui.components.asNameParts
import io.github.handsomevictor.weather.ui.components.withWholeWords
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.sectionTitle

/**
 * One column for each place. What the numbers mean stands above them, so that three columns fit on a small
 * phone. With very large letters each place gets a line of its own instead.
 */
@Composable
internal fun ComparisonTable(places: List<PlaceKey>, rows: List<TableRow>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val density = LocalDensity.current
        // The longest part that must not be broken.
        val word = remember(places, rows, style, measurer, density) {
            val words = places.flatMap { it.name.asNameParts() } + rows.flatMap { it.values }.flatMap { it.asValueParts() }
            with(density) { words.distinct().maxOf { measurer.measure(it, style, density = density).size.width }.toDp() }
        }
        val fits = word * places.size + COLUMN_GAP * (places.size - 1) <= maxWidth
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (places.isComparison && fits) Names(places)
            rows.forEachIndexed { index, row ->
                if (index > 0 || places.isComparison) HorizontalDivider(color = AppTheme.colors.divider)
                when {
                    !places.isComparison -> SingleValue(row)
                    fits -> Columns(row)
                    else -> Lines(places, row)
                }
            }
        }
    }
}

/** The names stand on one line, also when only some of them are Chinese. Chinese letters are taller. */
@Composable
private fun Names(places: List<PlaceKey>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            for (place in places) Box(Modifier.weight(1f)) { place.slot?.let { PlaceMark(it) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            val style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            for (place in places) PlaceText(place.name, style, Modifier.weight(1f).alignByBaseline())
        }
    }
}

@Composable
private fun SingleValue(row: TableRow) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = row.description },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val label = Modifier.weight(1f).alignByBaseline()
        Text(row.label, label, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Value(row.values.single(), Modifier.alignByBaseline())
    }
}

@Composable
private fun Columns(row: TableRow) {
    Column(Modifier.clearAndSetSemantics { contentDescription = row.description }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(row.label, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle)
        Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            for (value in row.values) Value(value, Modifier.weight(1f).alignByBaseline())
        }
    }
}

@Composable
private fun Lines(places: List<PlaceKey>, row: TableRow) {
    Column(Modifier.clearAndSetSemantics { contentDescription = row.description }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(row.label, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle)
        places.zip(row.values) { place, value ->
            PlaceName(place)
            Value(value, Modifier.padding(start = (MARK_WIDTH + 8).dp))
        }
    }
}

/** The row around it has the text for a screen reader. */
@Composable
private fun Value(text: String, modifier: Modifier = Modifier) {
    val shown = remember(text) { text.asValueParts().joinToString(" ") }
    Text(shown, modifier, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
}

/**
 * A number stays together with its unit, and a line may only end before the next number: "10 小时" and "12 分钟",
 * "Jul" and "13.5°".
 */
internal fun String.asValueParts(): List<String> =
    replace(BEFORE_UNIT, "\u00a0").split(' ').map { it.withWholeWords() }

/** With its kind of line before it. */
@Composable
internal fun PlaceName(place: PlaceKey) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        place.slot?.let { PlaceMark(it) }
        PlaceText(place.name, MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
    }
}

private val BEFORE_UNIT = Regex("(?<=\\d) (?=\\p{L})")

private val COLUMN_GAP = 12.dp
