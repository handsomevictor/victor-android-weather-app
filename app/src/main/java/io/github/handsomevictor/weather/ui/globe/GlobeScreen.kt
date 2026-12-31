package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import kotlinx.coroutines.delay

/** What the page asks for. */
internal interface GlobeActions {
    /** Which pictures are needed now. */
    fun onLook(new: GlobeLook)

    /** The user has seen that something is missing and wants it now. */
    fun retry()

    /** All pictures of the past and of the forecast. */
    fun downloadAll()
    fun stopDownload()

    fun choose(target: GlobeTarget)
    fun askForWeather()
    fun add()
    fun close()
}

@Composable
internal fun GlobeScreen(model: GlobeViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val point by model.point.collectAsStateWithLifecycle()
    val pictures = model.pictures.collectAsStateWithLifecycle()
    val lines = model.lines.collectAsStateWithLifecycle()
    val cities by model.cities.collectAsStateWithLifecycle()
    val download by model.download.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(locale) { model.onLanguage(locale) }
    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose {}
    }
    state?.let { GlobeScreen(it, pictures, lines, point, LocalUnits.current, model, cities, download) }
}

/**
 * @param pictures changes while the globe is drawn, like the [lines]. Mostly drawing reads them, so they are given as a [State].
 * @param point what the sheet shows. Null when it is closed.
 * @param cities of the world, see [globeCities].
 */
@Composable
internal fun GlobeScreen(
    state: GlobeState,
    pictures: State<LoadedPictures>,
    lines: State<GlobeLines?>,
    point: GlobePointState?,
    units: Units,
    actions: GlobeActions,
    cities: List<GlobeCity> = emptyList(),
    download: GlobeDownload? = null,
) {
    val resources = LocalResources.current
    // In another language, the resources are still the same object.
    val configuration = LocalConfiguration.current
    val texts = remember(resources, configuration, state.now) { GlobeTexts(resources) }
    val page = rememberGlobePage(state.home(texts.phone))
    val now by remember(state.forecast, page.layer, state.now) {
        derivedStateOf { state.forecast?.layers?.getValue(page.layer)?.let { pictures.value.bestFor(it.indexAt(state.now, page.layer), it.frames) } }
    }
    val frames = remember(state.forecast, page.layer, state.now, now) { page.show(state.forecast, state.now, now) }
    val reader = remember(texts, page.layer, frames, units) {
        GlobeReader(texts, resources, page.layer, frames, pictures, units)
    }
    TellLook(page, actions::onLook)

    val room = rememberGlobeRoom()
    val density = LocalDensity.current
    val title = stringResource(R.string.globe_point)
    val aboutPoint = @Composable { it: GlobePointState -> PointSheet(it, page, state, texts, reader, actions) }
    val homeButton = remember { MutableTransitionState(false) }
    homeButton.targetState = page.isAway && point == null
    BoxWithConstraints {
        val isWide = density.isBesideControls(IntSize(constraints.maxWidth, constraints.maxHeight))
        val layout = @Composable {
            GlobeLayout(
                onWindow = { page.motion.window = it },
                globe = { Globe(page, state, pictures, lines, reader, point?.point, units, actions, cities) },
                layers = { LayerChoice(page.layer, { page.layer = it }) },
                card = {
                    val card = @Composable { Card(page, state, download, pictures, texts, units, actions, isCovered = point != null) }
                    if (isWide) {
                        Box(contentAlignment = Alignment.BottomCenter) {
                            card()
                            SidePanel(point, title, actions::close, aboutPoint)
                        }
                    } else {
                        card()
                    }
                },
                corner = { HomeButton(homeButton, page::goHome) },
                isCardShort = state.hasOnlyProblem,
                room = room,
                onLabelRoom = { page.controls = it },
                // Not while it goes: a label must not come below it.
                isCornerFree = !homeButton.currentState && !homeButton.targetState,
                isPointInCard = isWide && point != null,
            )
        }
        if (isWide) return@BoxWithConstraints layout()
        val statusBar = WindowInsets.statusBars.getTop(density)
        val margin = with(density) { ABOVE_SHEET.toPx() }
        SheetPage(
            value = point,
            title = title,
            onClose = actions::close,
            onTop = { top ->
                room.leaveToSheet(top)
                page.openSheet = top?.let { Rect(0f, it, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) }
                if (top != null) point?.let { page.keepAbove(it.point, (top - margin).toDouble(), room.windowAtRest) }
            },
            onMoved = { page.sheet = it },
            highest = { density.highestSheet(it, statusBar) },
            sheet = aboutPoint,
            page = layout,
        )
    }
}

@Composable
private fun Globe(
    page: GlobePage, state: GlobeState, pictures: State<LoadedPictures>, lines: State<GlobeLines?>, reader: GlobeReader, chosen: GeoPoint?,
    units: Units, actions: GlobeActions, cities: List<GlobeCity>,
) {
    val colors = globeColors()
    val scenes = rememberGlobeScenes(page.layer, page.pictures, colors, page.time, pictures)
    val markers = rememberGlobeMarkers(state.places, page.layer, page.shown, units, cities)
    GlobeCanvas(
        page.motion, page.time, scenes, lines, pictures, units, markers, { page.labelRoom }, chosen, reader,
        onChoose = { if (it == null) actions.close() else actions.choose(it) },
    )
}

/** It gives its place to the sheet. Both look the same, so one must not shine through behind the other. */
@Composable
private fun Card(
    page: GlobePage, state: GlobeState, download: GlobeDownload?, pictures: State<LoadedPictures>, texts: GlobeTexts, units: Units, actions: GlobeActions,
    isCovered: Boolean,
) {
    val alpha = animateFloatAsState(if (isCovered) 0f else 1f, MaterialTheme.motionScheme.fastEffectsSpec())
    val isThere by remember { derivedStateOf { alpha.value > 0 } }
    if (!isThere && isCovered) return
    val reduceMotion = LocalReduceMotion.current
    val lack = lackOnScreen(page, pictures.value)
    Box(Modifier.graphicsLayer { this.alpha = alpha.value }.then(if (isCovered) Modifier.clearAndSetSemantics {} else Modifier)) {
        GlobeCard(
            state, download, page.layer, page.time, page.now, lack, texts, units, globeColors(),
            onPlay = {
                if (page.time.isPlaying) {
                    page.time.settle()
                } else {
                    // A picture that cannot be loaded is no reason to wait.
                    page.time.play(isSmooth = !reduceMotion, page.now) { pictures.value.lackOf(it) != Lack.Loading }
                }
            },
            onRetry = actions::retry,
            onDownload = actions::downloadAll,
            onStop = actions::stopDownload,
        )
    }
}

/** Why there is no weather on the globe. That it is loading is only said when it takes a while: a text that comes and goes disturbs. */
@Composable
private fun lackOnScreen(page: GlobePage, pictures: LoadedPictures): Lack? {
    val frames = page.pictures?.frames.orEmpty()
    val lack = frames.getOrNull(page.time.step)?.let(pictures::lackOf)
    // While the time runs, it stops in front of a picture that is not there yet.
    val next = if (page.time.isPlaying) frames.getOrNull(page.time.step + 1)?.let(pictures::lackOf) else null
    val isLoading = lack == Lack.Loading || next == Lack.Loading
    // Then it stops many times. Once it has said so, the text stays until all is there, otherwise the card would jump each time.
    val hasMore = page.time.isPlaying && frames.drop(page.time.step).any { pictures.lackOf(it) == Lack.Loading }
    var takesLong by remember(isLoading || hasMore) { mutableStateOf(false) }
    LaunchedEffect(isLoading) {
        delay(PATIENCE_MILLIS)
        if (isLoading) takesLong = true
    }
    return when {
        lack != null && lack != Lack.Loading -> lack
        (isLoading || hasMore) && takesLong -> Lack.Loading
        else -> Lack.NotNow.takeIf { page.isInstead }
    }
}

@Composable
private fun PointSheet(
    point: GlobePointState, page: GlobePage, state: GlobeState, texts: GlobeTexts, reader: GlobeReader, actions: GlobeActions,
) {
    GlobePointSheet(
        point, texts.coordinates(point.point, digits = 2), reader.sentenceAbout(point.point, page.time.step),
        onRetry = actions::askForWeather, onAdd = actions::add, onClose = actions::close,
    )
}

private const val PATIENCE_MILLIS = 400L

/** Between a chosen place and the sheet. */
private val ABOVE_SHEET = 24.dp
