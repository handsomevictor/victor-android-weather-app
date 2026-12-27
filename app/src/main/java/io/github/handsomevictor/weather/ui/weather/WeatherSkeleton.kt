package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.weather.sky.LocalOnSky
import kotlinx.coroutines.delay

/** Directly on the sky, the blocks for a card would be too bright or too dark. */
private val inHeader @Composable get() = LocalOnSky.current?.skeleton ?: AppTheme.colors.divider

/** The large number and the lines below it, as long as there is nothing to show. */
@Composable
fun NumberSkeleton() {
    val style = MaterialTheme.typography.displayLarge
    Box(Modifier.clearAndSetSemantics {}, Alignment.CenterStart) {
        Text("0", color = Color.Transparent, style = style)
        SkeletonBlock(104.dp, with(LocalDensity.current) { style.fontSize.toDp() * 0.7f }, color = inHeader)
    }
}

@Composable
fun DetailsSkeleton() {
    val updating = stringResource(R.string.weather_updating)
    Column(Modifier.clearAndSetSemantics { contentDescription = updating }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Line(MaterialTheme.typography.titleSmall, 180.dp, inHeader)
        Line(MaterialTheme.typography.bodySmall, 140.dp, inHeader)
    }
}

/** The cards in the places and sizes of the real ones, so that nothing jumps when the weather is there. */
@Composable
fun CardsSkeleton() {
    val label = MaterialTheme.typography.labelMedium
    // Finding the place and four tries to connect take a while. Without a word that looks as if it hangs.
    var isSlow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLOW_MILLIS)
        isSlow = true
    }
    WeatherCard(stringResource(R.string.hours_title)) {
        Column(Modifier.padding(horizontal = Dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isSlow) {
                Text(
                    stringResource(R.string.weather_slow), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                Line(MaterialTheme.typography.bodyMedium, 190.dp)
            }
            // What the line and the bars are.
            Line(MaterialTheme.typography.labelSmall, 130.dp)
            Row(Modifier.fillMaxWidth().height(CHART_HEIGHT.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                for (height in listOf(46, 52, 64, 72, 66, 58, 50, 44)) SkeletonBlock(12.dp, height.dp, Modifier.padding(bottom = 20.dp))
            }
        }
    }
    WeatherCard(stringResource(R.string.days_title, 16)) {
        Column(Modifier.padding(horizontal = Dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Line(MaterialTheme.typography.labelSmall, 60.dp)
            repeat(7) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Line(MaterialTheme.typography.bodyMedium, 48.dp)
                    Line(label, 72.dp)
                    Line(label, 140.dp)
                }
            }
        }
    }
}

/** As high as a line of text in [style], with a block as high as its letters. */
@Composable
private fun Line(style: TextStyle, width: Dp, color: Color = AppTheme.colors.divider) {
    Box(Modifier.clearAndSetSemantics {}, Alignment.CenterStart) {
        // Chinese lines are higher than English ones.
        Text(stringResource(R.string.days_today), color = Color.Transparent, style = style)
        SkeletonBlock(width, with(LocalDensity.current) { style.fontSize.toDp() }, color = color)
    }
}

private const val SLOW_MILLIS = 6_000L
