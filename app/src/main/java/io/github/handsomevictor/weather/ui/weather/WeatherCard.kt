package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.components.FittingName
import io.github.handsomevictor.weather.ui.components.TextWithDots
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle

/**
 * A card with a title. The content sets its own space at the sides, because a chart needs none.
 *
 * @param isName of a place. Its letters are smaller when a word would not fit into a line.
 */
@Composable
fun WeatherCard(title: String, modifier: Modifier = Modifier, isName: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface).padding(vertical = Dimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Somebody who hears the page can jump from card to card.
        val place = Modifier.padding(horizontal = Dimens.cardPadding).semantics { heading() }
        val style = MaterialTheme.typography.sectionTitle.copy(color = AppTheme.colors.textPrimary)
        if (isName) FittingName(title, style, place) else TextWithDots(title, place, style = style)
        content()
    }
}

/** A line for each number: its name at the left, the number at the right. With very large letters the number is below its name. */
@Composable
fun MetricTable(metrics: List<Metric>, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface)
            .padding(horizontal = Dimens.cardPadding, vertical = 6.dp),
    ) {
        metrics.forEachIndexed { index, metric ->
            if (index > 0) HorizontalDivider(color = AppTheme.colors.divider)
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 9.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                WholeWords(
                    stringResource(metric.label), Modifier.alignByBaseline().padding(end = 12.dp),
                    AppTheme.colors.textSecondary, MaterialTheme.typography.bodyMedium,
                )
                WholeWords(metric.value, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
