package io.github.handsomevictor.weather.ui.climate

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.SkeletonBlock

/** The first cards of a month, in the places and sizes of the real ones. */
@Composable
internal fun MonthSkeleton() {
    val small = MaterialTheme.typography.labelMedium
    Card(R.string.climate_temperature) {
        Line(MaterialTheme.typography.titleSmall, 260.dp)
        Column(Modifier.padding(top = 12.dp, bottom = 16.dp), Arrangement.spacedBy(24.dp)) {
            for ((left, width) in listOf(96.dp to 150.dp, 48.dp to 130.dp)) {
                Row(Modifier.fillMaxWidth().height(10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    SkeletonBlock(28.dp, 10.dp)
                    SkeletonBlock(width, 10.dp, Modifier.padding(start = left))
                }
            }
        }
        Line(small, 280.dp)
    }
    Card(R.string.climate_rain) {
        Line(MaterialTheme.typography.titleSmall, 230.dp)
        SkeletonBlock(320.dp, 8.dp)
        Line(MaterialTheme.typography.bodyMedium, 270.dp)
    }
    Card(R.string.climate_day_to_year) {
        repeat(3) {
            Row(Modifier.height(32.dp), Arrangement.spacedBy(10.dp)) {
                SkeletonBlock(28.dp, 16.dp)
                SkeletonBlock(280.dp, 16.dp)
            }
        }
    }
}

/** The cards of the whole year. */
@Composable
internal fun YearSkeleton() {
    val body = MaterialTheme.typography.bodyMedium
    Card(R.string.climate_year_temperature) {
        Line(MaterialTheme.typography.labelMedium, 60.dp)
        Line(body, 48.dp)
        Row(Modifier.fillMaxWidth().height(200.dp).padding(top = 12.dp, bottom = 24.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            for (height in listOf(30, 38, 60, 84, 112, 134, 146, 140, 116, 84, 54, 36)) SkeletonBlock(14.dp, height.dp)
        }
        Line(MaterialTheme.typography.labelMedium, 280.dp)
    }
    Card(R.string.climate_year_rain) {
        Row(Modifier.fillMaxWidth().height(200.dp).padding(top = 12.dp, bottom = 24.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            for (height in listOf(96, 84, 88, 80, 104, 92, 72, 76, 84, 100, 104, 112)) SkeletonBlock(14.dp, height.dp)
        }
    }
}

/** As high as a line of text in [style], with a block as high as its letters. */
@Composable
private fun Line(style: TextStyle, width: Dp) {
    Box(Modifier.clearAndSetSemantics {}, Alignment.CenterStart) {
        // Chinese lines are higher than English ones.
        Text(stringResource(R.string.climate_day), color = Color.Transparent, style = style)
        SkeletonBlock(width, with(LocalDensity.current) { style.fontSize.toDp() })
    }
}
