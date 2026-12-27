package io.github.handsomevictor.weather.ui.globe

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens

/**
 * A sheet that comes up from below when there is something to show. The page behind it can still be used: another tap on the globe
 * changes what the sheet says.
 *
 * @param value null when the sheet is closed.
 * @param onTop where the upper edge of the open sheet is, in pixels. Null when it closes.
 * @param onMoved which part of the page the sheet covers now, in every frame while it moves. Null when it is gone.
 * @param highest what the sheet may cover of a page with this height, in pixels.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T : Any> SheetPage(
    value: T?, title: String, onClose: () -> Unit, onTop: (Float?) -> Unit, onMoved: (Rect?) -> Unit, highest: (Int) -> Int,
    sheet: @Composable (T) -> Unit, page: @Composable () -> Unit,
) {
    val state = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val close by rememberUpdatedState(onClose)
    // On its way down, the sheet still says what it has said before.
    var shown by remember { mutableStateOf(value) }
    if (value != null) shown = value
    var pageHeight by remember { mutableIntStateOf(0) }
    var sheetHeight by remember { mutableIntStateOf(0) }
    var handleHeight by remember { mutableIntStateOf(0) }
    // It is looked at in every frame while the sheet moves, but it always stays the same.
    val pagePlace = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val currentOnMoved by rememberUpdatedState(onMoved)
    DisposableEffect(Unit) { onDispose { currentOnMoved(null) } }

    LaunchedEffect(value != null, sheetHeight > 0) {
        when {
            value == null -> {
                state.hide()
                shown = null
                sheetHeight = 0
                currentOnMoved(null)
            }
            // It can only move when its height is known.
            sheetHeight > 0 -> state.expand()
        }
    }
    LaunchedEffect(state) {
        var wasOpen = false
        snapshotFlow { state.currentValue }.collect {
            // A finger has pulled it down.
            if (it == SheetValue.Hidden && wasOpen) close()
            wasOpen = it == SheetValue.Expanded
        }
    }
    LaunchedEffect(value != null, pageHeight, sheetHeight, handleHeight) {
        if (value == null) onTop(null) else if (sheetHeight > 0) onTop((pageHeight - sheetHeight - handleHeight).toFloat())
    }
    BackHandler(enabled = value != null, onBack = onClose)

    BottomSheetScaffold(
        sheetContent = {
            shown?.let {
                Box(
                    Modifier.atMost { if (pageHeight == 0) Constraints.Infinity else highest(pageHeight) - handleHeight }
                        .onSizeChanged { size -> sheetHeight = size.height }
                        .onGloballyPositioned { place ->
                            val area = pagePlace[0]?.takeIf { it.isAttached }?.localBoundingBoxOf(place, clipBounds = false)
                            if (area != null) currentOnMoved(area.copy(top = area.top - handleHeight))
                        }
                        .semantics { paneTitle = title; isTraversalGroup = true; traversalIndex = -1f },
                ) { sheet(it) }
            }
        },
        modifier = Modifier.onSizeChanged { pageHeight = it.height }.onGloballyPositioned { pagePlace[0] = it },
        scaffoldState = rememberBottomSheetScaffoldState(state),
        sheetPeekHeight = 0.dp,
        sheetContainerColor = AppTheme.colors.surface,
        sheetContentColor = AppTheme.colors.textPrimary,
        sheetDragHandle = if (shown == null) null else ({ Handle(Modifier.onSizeChanged { handleHeight = it.height }) }),
        containerColor = AppTheme.colors.background,
        contentColor = AppTheme.colors.textPrimary,
        content = { page() },
    )
}

/** Only measuring asks for the [height]. */
private fun Modifier.atMost(height: () -> Int) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = height().coerceIn(0, constraints.maxHeight)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * The same beside the globe. In landscape a sheet from below would cover all of it.
 *
 * @param value null when there is nothing to say.
 */
@Composable
internal fun <T : Any> SidePanel(value: T?, title: String, onClose: () -> Unit, content: @Composable (T) -> Unit) {
    val alpha = animateFloatAsState(if (value == null) 0f else 1f, MaterialTheme.motionScheme.fastEffectsSpec())
    val isThere by remember { derivedStateOf { alpha.value > 0 } }
    // While it fades away, it still says what it has said before.
    var shown by remember { mutableStateOf(value) }
    if (value != null) shown = value
    BackHandler(enabled = value != null, onBack = onClose)
    val last = shown
    if (last == null || value == null && !isThere) return
    Box(
        Modifier.graphicsLayer { this.alpha = alpha.value }.clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface)
            .then(if (value == null) Modifier.clearAndSetSemantics {} else Modifier)
            .semantics { paneTitle = title; isTraversalGroup = true; traversalIndex = -1f }.padding(top = Dimens.cardPadding),
    ) { content(last) }
}

/** That of Material is too narrow for a finger that taps it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Handle(modifier: Modifier) = Box(modifier.width(96.dp), contentAlignment = Alignment.Center) { BottomSheetDefaults.DragHandle() }
