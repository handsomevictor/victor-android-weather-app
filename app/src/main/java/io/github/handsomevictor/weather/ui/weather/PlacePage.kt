package io.github.handsomevictor.weather.ui.weather

import android.Manifest
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.ui.components.OpenMeteoLink
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.rememberPermissionQuestion
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalAppColors
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.weather.sky.InFront
import io.github.handsomevictor.weather.ui.weather.sky.LocalOnSky
import io.github.handsomevictor.weather.ui.weather.sky.SkyBackground
import io.github.handsomevictor.weather.ui.weather.sky.TextPlaces
import io.github.handsomevictor.weather.ui.weather.sky.onSky
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/**
 * The weather of one place, from its name to the last card.
 *
 * @param away how far the page is swiped away, 0 when it is open and 1 when the next or the last page is. For
 *   drawing only: it changes in every frame of a swipe.
 * @param drawChart the chart was never on the screen, so its line is drawn from left to right.
 * @param alerts the first card, with its own gap below it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacePage(
    state: WeatherState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    away: () -> Float = { 0f },
    drawChart: Boolean = false,
    onChartShown: () -> Unit = {},
    onOpenClimate: () -> Unit = {},
    alerts: @Composable (Modifier) -> Unit = { shape -> state.place?.let { AlertsOf(it, shape) } },
) {
    val scroll = rememberScrollState()
    val header = remember(scroll) { HeaderState(scroll) }
    val place = remember(scroll, header) { PagePlace(scroll, header) }
    val shownPull = rememberPullToRefreshState()
    val pull = remember(shownPull) { PullState(shownPull) }
    PullFeedback(pull, state)
    // The cards only move in when they replace the skeleton. With saved weather they are simply there.
    var wasLoading by remember { mutableStateOf(false) }
    if (state.content == WeatherContent.Loading) wasLoading = true

    PullToRefreshBox(
        isRefreshing = state.isPulled,
        onRefresh = onRefresh,
        state = pull,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = pull, isRefreshing = state.isPulled, containerColor = AppTheme.colors.surface, color = AppTheme.colors.rain,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().zIndex(2f),
            )
        },
        modifier = modifier.fillMaxSize(),
    ) {
        val sky = LocalOnSky.current
        val sides = besideCamera
        if (sky != null) {
            SkyBackground(
                skyOf(state),
                isVisible = { abs(away()) < 1f },
                isBusy = { scroll.isScrollInProgress || away() != 0f },
                front = pageInFront(header, scroll),
            )
        }
        Shimmer(enabled = state.content == WeatherContent.Loading) {
            // Measured first, because the page starts where it ends. Drawn on top of the page.
            WeatherHeader(state, header, away, onRefresh, Modifier.zIndex(1f).windowInsetsPadding(sides))
            val colors = AppTheme.colors
            CompositionLocalProvider(LocalAppColors provides if (sky == null) colors else remember(colors) { colors.onSky() }) {
                PageCards(place, scroll, header, Modifier.fillMaxSize().windowInsetsPadding(sides), endsAtHeader = sky != null) {
                    alerts(Modifier.layoutId(BRINGS_GAP))
                    when (val content = state.content) {
                        is WeatherContent.Loaded -> Cards(state.place, content.page, wasLoading, drawChart, onChartShown, onOpenClimate)
                        WeatherContent.Loading -> CardsSkeleton()
                        is WeatherContent.Problem -> ProblemCard(content.text, onRefresh)
                        WeatherContent.NeedsLocation -> LocationCard(onRefresh)
                    }
                }
            }
        }
    }
}

/** In landscape the camera or the system buttons can be at the side. Only the sky is drawn behind them. */
internal val besideCamera: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

@Composable
private fun pageInFront(header: HeaderState, scroll: ScrollState): InFront {
    val sides = besideCamera
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    return remember(header, scroll, sides, direction, density) {
        object : InFront {
            private val left get() = sides.getLeft(density, direction).toFloat()
            override val textEnd get() = header.expandedHeight.toFloat()
            override val textRight get() = left + header.textRight
            override val textCorner get() = header.textCorner + Offset(left, 0f)

            override fun addTexts(places: TextPlaces, everywhere: Boolean) {
                header.addTexts(places, everywhere)
                places.moveBy(left)
            }

            override fun firstCard(size: Size): Rect {
                val top = header.expandedHeight - scroll.value
                // Nothing splashes behind the texts at the top.
                if (top < header.collapsedHeight) return Rect.Zero
                val edge = with(density) { Dimens.pagePadding.toPx() }
                return Rect(left + edge, top.toFloat(), size.width - sides.getRight(density, direction) - edge, size.height)
            }
        }
    }
}

/** Without weather, a sky that says nothing about it. */
private fun skyOf(state: WeatherState): Sky = (state.content as? WeatherContent.Loaded)?.page?.sky ?: Sky.Unknown

@Composable
private fun Cards(
    place: Place?,
    page: WeatherPage,
    animate: Boolean,
    drawChart: Boolean,
    onChartShown: () -> Unit,
    onOpenClimate: () -> Unit,
) {
    page.hours?.let { HoursCard(it, drawChart, onChartShown, Modifier.layoutId("hours").enter(0, animate)) }
    page.days?.let { DaysCard(it, Modifier.layoutId("days").enter(1, animate)) }
    place?.let {
        TrendOf(it, Modifier.layoutId("trend").enter(2, animate))
        ClimateOf(it, onOpenClimate, Modifier.layoutId("climate").enter(3, animate))
    }
    val metrics = page.metrics + listOfNotNull(place?.let { lastYearOf(it) })
    if (metrics.isNotEmpty()) MetricTable(metrics, Modifier.layoutId("metrics").enter(4, animate))
    // The cards are readable on every sky, a line of text below them is not.
    val behind = if (LocalOnSky.current == null) Modifier else Modifier.clip(MaterialTheme.shapes.medium).background(AppTheme.colors.surface)
    OpenMeteoLink(Modifier.layoutId("source").enter(5, animate).then(behind))
}

/**
 * Material hides its indicator whenever a finger leaves the page, also when there is none. The page then
 * stands still for one frame before it goes on by itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
private class PullState(private val state: PullToRefreshState) : PullToRefreshState by state {
    override suspend fun animateToHidden() {
        if (state.distanceFraction > 0f) state.animateToHidden()
    }
}

/** Fades in and moves up a little, one card after the other. */
@Composable
private fun Modifier.enter(index: Int, animate: Boolean): Modifier {
    // Without animations there is no order either: the pauses between the cards would stay.
    val moves = animate && !LocalReduceMotion.current
    val shown = remember { Animatable(if (moves) 0f else 1f) }
    val motion = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (shown.value == 1f) return@LaunchedEffect
        delay(index * 30L)
        shown.animateTo(1f, motion)
    }
    return graphicsLayer {
        alpha = shown.value.coerceIn(0f, 1f)
        translationY = (1 - shown.value) * 8.dp.toPx()
    }
}

/** A light tap when the pull is far enough, another one when it brought nothing. None for a success. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PullFeedback(pull: PullToRefreshState, state: WeatherState) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pull) {
        var isArmed = true
        snapshotFlow { pull.distanceFraction }.collect { distance ->
            if (distance >= 1f && isArmed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            if (distance >= 1f) isArmed = false else if (distance == 0f) isArmed = true
        }
    }
    val current = remember { mutableStateOf(state) }.apply { value = state }
    LaunchedEffect(Unit) {
        snapshotFlow { current.value.isPulled }.drop(1).collect { isPulled ->
            if (!isPulled && current.value.hasFailed) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        }
    }
}

/** Stands where the weather would be. */
@Composable
private fun ProblemCard(@StringRes text: Int, onRetry: () -> Unit) {
    WeatherCard(stringResource(R.string.tab_weather), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Message(stringResource(text), stringResource(R.string.problem_retry), onRetry)
    }
}

@Composable
private fun LocationCard(onAllowed: () -> Unit) {
    val ask = rememberPermissionQuestion(Manifest.permission.ACCESS_COARSE_LOCATION) { isGranted -> if (isGranted) onAllowed() }
    WeatherCard(stringResource(R.string.location_question)) {
        Message(stringResource(R.string.location_reason), stringResource(R.string.location_allow)) {
            ask()
        }
    }
}

@Composable
private fun Message(text: String, action: String, onClick: () -> Unit) {
    Column(Modifier.padding(horizontal = Dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        Button(onClick) { Text(action, fontWeight = FontWeight.SemiBold) }
    }
}
