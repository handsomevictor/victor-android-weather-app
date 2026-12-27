package io.github.handsomevictor.weather.ui.trend

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.MultiParagraphIntrinsics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.reconnections
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.WeekTrend
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import io.github.handsomevictor.weather.ui.weather.WeatherCard
import java.time.LocalDate
import kotlin.math.ceil

/** How the third to the sixth week will differ from the usual weather. It asks the source only while it is on the screen. */
@Composable
fun LongTrendOf(
    place: Place,
    modifier: Modifier = Modifier,
    model: TrendViewModel = hiltViewModel<TrendViewModel, TrendViewModel.Factory>(key = "trend ${place.point}") { it.create(place.point) },
) {
    val state by model.state.collectAsStateWithLifecycle()
    var isVisible by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, isVisible) {
        if (!isVisible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.refresh()
            context.reconnections().collect { model.refresh() }
        }
    }
    // Half of the card, because the bottom bar covers the lowest part of the window.
    TrendCard(state, isVisible, model::refresh, modifier.onVisibilityChanged(minFractionVisible = 0.5f) { isVisible = it })
}

/** @param isVisible the light over the skeleton only moves where somebody sees it. */
@Composable
fun TrendCard(state: TrendState, isVisible: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    if (state == TrendState.Nothing) return
    WeatherCard(stringResource(R.string.trend_title), modifier) {
        Column(Modifier.padding(horizontal = Dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (state) {
                is TrendState.Loaded -> Weeks(state.weeks)
                is TrendState.Failed -> Problem(state.reason, onRetry)
                else -> Shimmer(enabled = isVisible) { Weeks(EXAMPLE, isSkeleton = true) }
            }
            if (state !is TrendState.Failed) {
                Text(
                    stringResource(R.string.trend_uncertain), color = AppTheme.colors.textSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun Weeks(weeks: List<WeekTrend>, isSkeleton: Boolean = false) {
    val resources = LocalResources.current
    val units = LocalUnits.current
    val style = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    // After a change of the language, the resources are the same object with other texts.
    val texts = remember(weeks, units, LocalConfiguration.current) { weeks.map { resources.write(it, units) } }
    // The widest text of each column, so that the columns of all rows line up.
    val columns = remember(texts, density, fonts, style) {
        fun width(text: String) = MultiParagraphIntrinsics(AnnotatedString(text), style, emptyList(), density, fonts).maxIntrinsicWidth
        listOf(WeekText::dates, WeekText::temperature, WeekText::precipitation)
            .map { column -> ceil(texts.maxOf { width(column(it)) }).toInt() }
    }
    texts.forEach { week ->
        Line(columns, Modifier.clearAndSetSemantics { if (!isSkeleton) contentDescription = week.description }) {
            Cell(week.dates, isSkeleton, AppTheme.colors.textSecondary)
            Cell(week.temperature, isSkeleton, AppTheme.colors.textPrimary)
            Cell(week.precipitation, isSkeleton, AppTheme.colors.textPrimary)
        }
    }
}

@Composable
private fun Cell(text: String, isSkeleton: Boolean, color: Color) {
    Box {
        Text(text, color = if (isSkeleton) Color.Transparent else color, style = MaterialTheme.typography.bodyMedium)
        if (isSkeleton) SkeletonBlock(0.dp, 0.dp, Modifier.matchParentSize().padding(vertical = 3.dp))
    }
}

/** Three columns. When they do not fit side by side, the dates get their own line, and then everything does. */
@Composable
private fun Line(columns: List<Int>, modifier: Modifier, cells: @Composable () -> Unit) {
    Layout(cells, modifier) { (datesText, temperatureText, precipitationText), constraints ->
        val gap = 12.dp.roundToPx()
        val width = constraints.maxWidth
        val (datesWidth, temperatureWidth, precipitationWidth) = columns
        val dates = datesText.measure(Constraints(maxWidth = width))
        val temperature = temperatureText.measure(Constraints(maxWidth = width))
        val precipitation = precipitationText.measure(Constraints(maxWidth = width))
        // Chinese characters and digits have different heights.
        val line = maxOf(dates[FirstBaseline], temperature[FirstBaseline], precipitation[FirstBaseline])
        fun top(baseline: Int) = line - baseline
        val height = maxOf(
            top(dates[FirstBaseline]) + dates.height, top(temperature[FirstBaseline]) + temperature.height,
            top(precipitation[FirstBaseline]) + precipitation.height,
        )
        val rest = width - datesWidth - temperatureWidth - precipitationWidth
        when {
            rest >= 2 * gap -> layout(width, height) {
                dates.place(0, top(dates[FirstBaseline]))
                temperature.place(datesWidth + rest / 2, top(temperature[FirstBaseline]))
                precipitation.place(width - precipitationWidth, top(precipitation[FirstBaseline]))
            }
            temperatureWidth + precipitationWidth + gap <= width -> layout(width, dates.height + height) {
                dates.place(0, 0)
                temperature.place(0, dates.height + top(temperature[FirstBaseline]))
                // At the same place in every line: in the middle, or as far to the right as the longer texts need.
                val left = maxOf(width / 2, temperatureWidth + gap).coerceAtMost(width - precipitationWidth)
                precipitation.place(left, dates.height + top(precipitation[FirstBaseline]))
            }
            else -> layout(width, dates.height + temperature.height + precipitation.height) {
                dates.place(0, 0)
                temperature.place(0, dates.height)
                precipitation.place(0, dates.height + temperature.height)
            }
        }
    }
}

@Composable
private fun Problem(reason: FailureReason, onRetry: () -> Unit) {
    Text(
        stringResource(reason.text), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
    )
    Button(onRetry) { Text(stringResource(R.string.problem_retry), fontWeight = FontWeight.SemiBold) }
}

@get:StringRes
private val FailureReason.text: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.problem_no_connection
        FailureReason.Unreachable -> R.string.problem_unreachable
        FailureReason.SourceError -> R.string.problem_source_error
        FailureReason.Paused -> R.string.problem_paused
        FailureReason.UnreadableAnswer -> R.string.problem_unreadable
    }

/** As large as a real answer. It is never shown, only blocks of its size. */
private val EXAMPLE = List(4) { WeekTrend(LocalDate.of(2027, 1, 4).plusWeeks(it.toLong()), temperature = 2.0, precipitation = 8.0) }
