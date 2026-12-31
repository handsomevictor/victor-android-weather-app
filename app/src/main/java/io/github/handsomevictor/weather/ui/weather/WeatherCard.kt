package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.components.TextWithDots
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle

/** A card with a small title. The content sets its own space at the sides, because a chart needs none. */
@Composable
fun WeatherCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface).padding(vertical = Dimens.cardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextWithDots(
            // Somebody who hears the page can jump from card to card.
            title, Modifier.padding(horizontal = Dimens.cardPadding).semantics { heading() },
            color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle,
        )
        content()
    }
}

/** Small cards side by side. Only one in a row when the text is very large. */
@Composable
fun MetricGrid(metrics: List<Metric>, modifier: Modifier = Modifier) {
    val screen = LocalWindowInfo.current.containerDpSize.width - Dimens.pagePadding * 2
    // Smaller letters make the texts smaller, not the cards.
    val room = NARROWEST_CARD * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val columns = (screen / room).toInt().coerceIn(1, 4).let { if (it == 3) 2 else it }
    val style = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        metrics.chunked(columns).forEach { row ->
            // Chinese letters are taller, and "南" would push its number below the one in the next card.
            val baselines = remember(row, style, measurer) { row.map { measurer.measure(it.value, style).firstBaseline } }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { index, metric ->
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.medium).background(AppTheme.colors.surface)
                            .padding(horizontal = 14.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(metric.label), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle)
                        val down = with(LocalDensity.current) { (baselines.max() - baselines[index]).toDp() }
                        WholeWords(metric.value, Modifier.padding(top = down), style = style)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val NARROWEST_CARD = 105.dp
