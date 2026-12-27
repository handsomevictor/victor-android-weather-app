package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.handsomevictor.weather.ui.StartPictureUntil
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.theme.LightSignsAtTheTop
import io.github.handsomevictor.weather.ui.weather.sky.LocalOnSky
import io.github.handsomevictor.weather.ui.weather.sky.onSky
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

@Composable
fun WeatherScreen(onOpenPlaces: () -> Unit, onOpenClimate: () -> Unit, model: WeatherViewModel = hiltViewModel()) {
    val pages by model.pages.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(locale) { model.onLanguage(locale) }
    StartPictureUntil(pages != null)
    val shown = pages ?: return
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(shown, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.keepReady(shown) } }

    val showsSky by model.showsSky.collectAsStateWithLifecycle()
    WithSky(showsSky) {
        WeatherPager(shown, model.open, onOpenPlaces) { page, isOpen, away ->
            val state by model.state(page).collectAsStateWithLifecycle()
            state?.let {
                PlacePage(
                    it, onRefresh = { model.refresh(page) }, away = away,
                    // Not on a page beside the open one, where nobody would see it.
                    drawChart = isOpen && !model.chartWasShown, onChartShown = { if (isOpen) model.chartWasShown = true },
                    onOpenClimate = onOpenClimate,
                )
            }
        }
    }
}

/** The pages inside show the sky behind the weather when it [isShown]. The clock and the other signs of Android are then white, also in the light theme. */
@Composable
internal fun WithSky(isShown: Boolean, content: @Composable () -> Unit) {
    if (isShown) LightSignsAtTheTop()
    CompositionLocalProvider(LocalOnSky provides if (isShown) onSky() else null, content = content)
}

/**
 * One page for every place, side by side. The buttons and the dots above them stand still.
 *
 * @param pages the keys of the places in their order. The open place stays open when others come, go or move.
 * @param page draws one page. `isOpen` says whether it is the open one when it appears. `away` is for drawing,
 *   see [PlacePage].
 */
@Composable
fun WeatherPager(
    pages: List<Long>,
    open: OpenPlace,
    onOpenPlaces: () -> Unit,
    page: @Composable (page: Long, isOpen: Boolean, away: () -> Float) -> Unit,
) {
    val current by rememberUpdatedState(pages)
    val pager = remember { PagerState(current.indexOf(open.firstOf(current))) { current.size } }
    val wanted by open.wanted.collectAsStateWithLifecycle()
    // Before the next layout, so that no other page is seen for a moment.
    SideEffect(wanted, pages) {
        val key = wanted?.takeIf { it in pages } ?: return@SideEffect
        pager.requestScrollToPage(pages.indexOf(key))
        open.onOpened(key)
    }
    PagerFeedback(pager, open)

    // The pages beside the open one are prepared, but not while the first one appears.
    var neighbours by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(FIRST_MOMENTS_MILLIS)
        neighbours = 1
    }
    // A pager is a group for itself, but a screen reader needs the buttons between the name and the weather on the page.
    Box(Modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize().semantics { isTraversalGroup = false }.swipesPages(pager, isEnabled = pages.size > 1),
            beyondViewportPageCount = neighbours,
            userScrollEnabled = false, key = { pages[it] }, pageNestedScrollConnection = NoNestedSwipes, overscrollEffect = null,
        ) { index ->
            val isOpen = remember { Snapshot.withoutReadObservation { index == pager.currentPage } }
            page(pages[index], isOpen) { pager.currentPage - index + pager.currentPageOffsetFraction }
        }
        WeatherTopBar(pager, onOpenPlaces)
    }
}

@Composable
private fun PagerFeedback(pager: PagerState, open: OpenPlace) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pager, open) {
        // From the layout: right after a change of the list, the numbers of the pages can still be the old ones.
        launch { snapshotFlow { pager.openKey() }.filterNotNull().collect { open.onShown(it) } }
        // A light tap when a swipe has ended on another page.
        var before = pager.settledPage
        snapshotFlow { pager.isScrollInProgress }.collect { isMoving ->
            if (isMoving) before = pager.settledPage else if (pager.settledPage != before) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }
}

private fun PagerState.openKey(): Long? = layoutInfo.visiblePagesInfo.firstOrNull { it.index == settledPage }?.key as? Long

/** The first page draws its chart during this time. */
private const val FIRST_MOMENTS_MILLIS = 700L
