package io.github.handsomevictor.weather.ui.climate

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay

/** Everything that the user can do on the climate page. */
@Immutable
data class ClimateActions(
    /** With the place that is replaced, or null to add one. */
    val onChoosePlace: (Place?) -> Unit = {},
    val onRemove: (Place) -> Unit = {},
    val onMonth: (Int) -> Unit = {},
    val onYear: () -> Unit = {},
    val onCancel: (Place) -> Unit = {},
    val onLoad: (Place) -> Unit = {},
)

/** @param onChoosePlace gets the place that is replaced, or null when another one is added. */
@Composable
fun ClimateScreen(onChoosePlace: (Place?) -> Unit, model: ClimateViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val view by model.view.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(locale) { model.onLanguage(locale) }
    val actions = remember(model, onChoosePlace) {
        ClimateActions(onChoosePlace, model::remove, model::showMonth, model::showYear, model::cancel, model::load)
    }
    val shown = state
    if (shown == null) {
        // For some milliseconds, until the database has answered.
        Title(Modifier.statusBarsPadding().padding(horizontal = Dimens.pagePadding))
    } else {
        ClimateScreen(shown, view, actions, drawChart = !model.chartWasShown, onChartShown = { model.chartWasShown = true })
    }
}

@Composable
private fun Title(modifier: Modifier = Modifier) = Text(
    stringResource(R.string.tab_climate), modifier.padding(vertical = 12.dp).semantics { heading() },
    style = MaterialTheme.typography.headlineSmall,
)

/** What the page is made of. */
private enum class Cards { Month, Comparison, Year }

/** @param drawChart the chart of the year was never on the screen, so its lines are drawn from left to right. */
@Composable
fun ClimateScreen(
    state: ClimateState,
    view: ClimateView,
    actions: ClimateActions,
    drawChart: Boolean = false,
    onChartShown: () -> Unit = {},
) = key(view.visit) {
    // With the key, a new visit does not find how far the last one had scrolled.
    ClimatePage(state, view, actions, drawChart, onChartShown)
}

@Composable
private fun ClimatePage(state: ClimateState, view: ClimateView, actions: ClimateActions, drawChart: Boolean, onChartShown: () -> Unit) {
    val scroll = rememberScrollState()
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    val header = remember(scroll) { PinnedHeader(scroll) }
    header.statusBar = statusBar
    val month = view.month ?: state.nextMonth
    val pages = state.pages
    // The cards only move in when they replace the skeleton. With saved data they are simply there.
    var wasLoading by remember { mutableStateOf(false) }
    if (pages == null) wasLoading = true
    val cards = when {
        view.isYear -> Cards.Year
        pages != null && pages.places.isComparison -> Cards.Comparison
        else -> Cards.Month
    }
    val firstCards = remember { cards }
    var hasSwitched by remember { mutableStateOf(false) }
    if (cards != firstCards) hasSwitched = true

    // Added when it is needed, so that it comes before the one of the tabs.
    if (view.cameFromYear) BackHandler(onBack = { header.toTop(); actions.onYear() })

    Shimmer(enabled = state.isLoading) {
        val background = AppTheme.colors.background
        // Nothing of the page is visible behind the clock.
        val clear = Modifier.drawWithContent { drawContent(); drawRect(background, size = Size(size.width, statusBar.toFloat())) }
        Column(clear.fillMaxSize().verticalScroll(scroll, flingBehavior = rememberSmoothFling())) {
            Column(Modifier.onSizeChanged { header.height = it.height }.statusBarsPadding().padding(horizontal = Dimens.pagePadding)) {
                Title()
                PlaceChips(
                    state.places, state.canAdd, onChange = { actions.onChoosePlace(it.place) }, onRemove = { actions.onRemove(it.place) },
                    onAdd = { actions.onChoosePlace(null) },
                )
            }
            if (state.places.isNotEmpty()) {
                MonthChips(
                    month, view.isYear, onMonth = { if (view.isYear) header.toTop(); actions.onMonth(it) },
                    onYear = { header.toTop(); actions.onYear() }, Modifier.zIndex(1f).pinned(header),
                )
            }
            Downloads(state, actions, Modifier.padding(horizontal = Dimens.pagePadding).padding(top = 8.dp))
            Column(
                Modifier.padding(horizontal = Dimens.pagePadding).padding(bottom = Dimens.pagePadding),
                Arrangement.spacedBy(Dimens.cardGap),
            ) {
                if (state.places.isEmpty()) NoPlace(onChoose = { actions.onChoosePlace(null) })
                if (pages != null) key(cards) {
                    val shows = Modifier.appear(hasSwitched)
                    val modifier = @Composable { index: Int -> shows.enter(index, animate = wasLoading && !hasSwitched) }
                    if (view.isYear) {
                        YearCards(pages, drawChart, onChartShown, onOpenMonth = { header.toTop(); actions.onMonth(it) }, modifier)
                    } else {
                        MonthCards(month, pages.months[month - 1], pages.places, modifier)
                    }
                } else if (state.isLoading) {
                    if (view.isYear) YearSkeleton() else MonthSkeleton()
                }
                val note = pages?.note ?: stringResource(R.string.climate_note_meaning)
                Text(
                    note.withBreaksInLongNames(), Modifier.padding(horizontal = 4.dp),
                    color = AppTheme.colors.textTertiary, style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private val ClimateState.isLoading: Boolean get() = pages == null && downloads.any { it.action == DownloadAction.Cancel }

/** The cards of the running downloads. When one is ready, its card makes room for the numbers. */
@Composable
private fun Downloads(state: ClimateState, actions: ClimateActions, modifier: Modifier) {
    val motion = MaterialTheme.motionScheme
    val reduceMotion = LocalReduceMotion.current
    Column(modifier) {
        for ((place) in state.places) key(place.point) {
            val download = state.downloads.find { it.place.point == place.point }
            // Still needed while the card goes away.
            var last by remember { mutableStateOf(download) }
            if (download != null) last = download
            val card = @Composable {
                val gap = Modifier.padding(bottom = Dimens.cardGap)
                last?.let { DownloadCard(it, { actions.onCancel(place) }, { actions.onLoad(place) }, gap) }
            }
            if (reduceMotion) {
                if (download != null) card()
            } else {
                AnimatedVisibility(
                    visible = download != null,
                    enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                    exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                ) { card() }
            }
        }
    }
}

@Composable
private fun NoPlace(onChoose: () -> Unit) {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.climate_no_place), style = MaterialTheme.typography.bodyLarge)
        Button(onChoose, Modifier.heightIn(min = Dimens.touchTarget)) {
            Text(stringResource(R.string.climate_choose_place), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The whole year at the places, to compare them. */
@Composable
private fun YearCards(
    pages: ClimatePages,
    drawChart: Boolean,
    onChartShown: () -> Unit,
    onOpenMonth: (Int) -> Unit,
    modifier: @Composable (Int) -> Modifier,
) {
    LaunchedEffect(Unit) { onChartShown() }
    // Only the first time counts, also when the page is updated while the line is drawn.
    val draw = remember { drawChart }
    YearChartCard(
        stringResource(R.string.climate_year_temperature), stringResource(R.string.climate_touch_days),
        pages.year.temperature, pages.places, YearChartKind.Lines, draw, onOpenMonth, modifier(0),
    )
    YearChartCard(
        stringResource(R.string.climate_year_rain), stringResource(R.string.climate_touch_months),
        pages.year.rain, pages.places, YearChartKind.Bars, draw, onOpenMonth, modifier(1),
    )
    Card(R.string.climate_year_table, modifier(2)) {
        ComparisonTable(pages.places, pages.year.table)
        if (!pages.places.isComparison) Note(stringResource(R.string.climate_compare_hint))
    }
}

/** The months stay below the status bar while the page scrolls under them. Read only in the draw phase. */
@Stable
private class PinnedHeader(private val scroll: ScrollState) {
    /** Everything above the months, with the status bar. */
    var height by mutableIntStateOf(0)
    var statusBar by mutableIntStateOf(0)

    /** How far the page has gone on after the months have reached their place. */
    val passed: Int get() = (scroll.value - (height - statusBar)).coerceAtLeast(0)

    /** For other content: it starts right below the months. Happens in the same frame. */
    fun toTop() {
        scroll.dispatchRawDelta(-passed.toFloat())
    }
}

@Composable
private fun Modifier.pinned(header: PinnedHeader): Modifier {
    val color = AppTheme.colors.background
    return graphicsLayer { translationY = header.passed.toFloat() }.background(color)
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

/** Other cards, for example the ones of the whole year, fade in where the old ones were. */
@Composable
private fun Modifier.appear(animate: Boolean): Modifier {
    val shown = remember { Animatable(if (animate) 0f else 1f) }
    val motion = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(Unit) { shown.animateTo(1f, motion) }
    return if (LocalReduceMotion.current) this else graphicsLayer { alpha = shown.value }
}
