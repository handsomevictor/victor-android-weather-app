package io.github.handsomevictor.weather.ui.places

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.ui.components.Accent
import io.github.handsomevictor.weather.ui.components.FittingTitle
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.accent
import io.github.handsomevictor.weather.ui.components.icon
import io.github.handsomevictor.weather.ui.components.label
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.drop

/**
 * All places. The one where the phone is stays at the top. The others can be moved, and deleted with a swipe to the side.
 *
 * @param mayFindPhone the user has allowed the app to look for the phone.
 */
@Composable
internal fun PlacesList(
    items: List<PlaceItem>,
    onOpen: (Long) -> Unit,
    onDelete: (PlaceItem) -> Unit,
    onMove: (key: Long, to: Int) -> Unit,
    mayFindPhone: Boolean,
    onFindPhone: () -> Unit,
) {
    val here = items.firstOrNull { it.key == HERE }
    val saved = remember(items) { items.filter { it.key != HERE }.associateBy { it.key } }
    // Not from the map: two maps are equal in every order.
    val keys = remember(items) { items.map { it.key }.filter { it != HERE } }
    val list = rememberLazyListState()
    val reorder = rememberReorder(list, keys, onMove)
    val order = reorder.order(keys)
    val isMovable = keys.size > 1
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), list, contentPadding = PaddingValues(Dimens.pagePadding, TOP), verticalArrangement = Arrangement.spacedBy(8.dp),
            flingBehavior = rememberSmoothFling(), userScrollEnabled = reorder.moving == null,
        ) {
            item(HERE, "here") {
                if (here != null) {
                    // It cannot be swiped away. Without this, trying it would count as a tap.
                    val stays = Modifier.draggable(rememberDraggableState {}, Orientation.Horizontal)
                    PlaceCard(here, Modifier.clickable(role = Role.Button) { onOpen(HERE) }.then(stays))
                } else {
                    FindPhoneCard(mayFindPhone, onFindPhone)
                }
            }
            items(order, key = { it }, contentType = { "saved" }) { key ->
                SavedPlace(saved.getValue(key), order.indexOf(key), order.size, reorder, onOpen, onDelete, onMove)
            }
            if (keys.isNotEmpty()) item("hint", "hint") { Hint(isMovable, Modifier.moves(this)) }
        }
        InTheHand(reorder, saved)
    }
}

/** The row that the user moves, above all the others. */
@Composable
private fun InTheHand(reorder: Reorder, saved: Map<Long, PlaceItem>) {
    val item = saved[reorder.moving] ?: return
    val shape = MaterialTheme.shapes.medium
    val colors = AppTheme.colors
    PlaceCard(
        item,
        Modifier.clearAndSetSemantics {},
        Modifier.padding(horizontal = Dimens.pagePadding).graphicsLayer {
            translationY = reorder.top + TOP.toPx()
            shadowElevation = reorder.lift * 8.dp.toPx()
            this.shape = shape
            scaleX = 1 + 0.02f * reorder.lift
            scaleY = scaleX
        },
        // A shadow alone is hard to see in the dark.
        color = if (colors.isDark) colors.divider else colors.surface,
        hasHandle = true,
    )
}

@Composable
private fun LazyItemScope.SavedPlace(
    item: PlaceItem,
    index: Int,
    count: Int,
    reorder: Reorder,
    onOpen: (Long) -> Unit,
    onDelete: (PlaceItem) -> Unit,
    onMove: (key: Long, to: Int) -> Unit,
) {
    val key = item.key
    val texts = LocalResources.current
    val actions = listOfNotNull(
        if (index > 0) CustomAccessibilityAction(texts.getString(R.string.places_move_up)) { onMove(key, index - 1); true } else null,
        if (index < count - 1) CustomAccessibilityAction(texts.getString(R.string.places_move_down)) { onMove(key, index + 1); true } else null,
        CustomAccessibilityAction(texts.getString(R.string.places_delete)) { onDelete(item); true },
    )
    SwipeToDelete(
        onDeleted = { onDelete(item) },
        // The one in the hand is already where it belongs when it is let go.
        Modifier.moves(this, isInHand = reorder.moving == key).graphicsLayer { alpha = if (reorder.moving == key) 0f else 1f },
    ) {
        PlaceCard(
            item,
            Modifier.clickable(role = Role.Button) { onOpen(key) }
                .then(if (count > 1) Modifier.dragAfterLongPress(reorder, key) else Modifier)
                .semantics { customActions = actions },
            hasHandle = count > 1,
            handle = Modifier.dragHandle(reorder, key),
        )
    }
}

/** To its new place, when another row comes or goes. */
@Composable
private fun Modifier.moves(item: LazyItemScope, isInHand: Boolean = false): Modifier {
    if (LocalReduceMotion.current) return this
    val motion = MaterialTheme.motionScheme
    return with(item) {
        animateItem(motion.defaultEffectsSpec(), if (isInHand) null else motion.defaultSpatialSpec(), motion.fastEffectsSpec())
    }
}

/** Swiped to one of the sides, a row goes away. */
@Composable
private fun SwipeToDelete(onDeleted: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    // Not saved: a place that comes back would be deleted again at once.
    // Half of the way, where the phone also ticks. The library ignores another value when the finger rests before it leaves.
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { it * 0.5f } }
    val haptics = LocalHapticFeedback.current
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    LaunchedEffect(state) {
        snapshotFlow { state.targetValue }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
    val colors = AppTheme.colors.alertRed
    SwipeToDismissBox(
        state,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().drawBehind {
                    if (state.dismissDirection != SwipeToDismissBoxValue.Settled) drawRoundRect(colors.surface, cornerRadius = CornerRadius(16.dp.toPx()))
                }.padding(horizontal = 20.dp),
            ) {
                for ((side, direction) in listOf(
                    Alignment.CenterStart to SwipeToDismissBoxValue.StartToEnd, Alignment.CenterEnd to SwipeToDismissBoxValue.EndToStart,
                )) {
                    Icon(
                        painterResource(R.drawable.ic_delete), contentDescription = null,
                        Modifier.align(side).size(22.dp).graphicsLayer { alpha = if (state.dismissDirection == direction) 1f else 0f },
                        tint = colors.text,
                    )
                }
            }
        },
        modifier,
        onDismiss = remember { { currentOnDeleted() } },
    ) {
        content()
    }
}

/**
 * @param touch what happens when the row is touched.
 * @param handle what happens when the handle is touched.
 */
@Composable
private fun PlaceCard(
    item: PlaceItem,
    touch: Modifier,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colors.surface,
    shape: Shape = MaterialTheme.shapes.medium,
    hasHandle: Boolean = false,
    handle: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val isHere = item.key == HERE
    val name = item.name.ifEmpty { stringResource(R.string.place_current) }
    val details = if (isHere && item.name.isNotEmpty()) stringResource(R.string.weather_my_location) else regionAndCountry(item.region, item.country)
    Row(
        modifier.fillMaxWidth().clip(shape).background(color).then(touch).heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).padding(start = Dimens.cardPadding, end = if (hasHandle) 0.dp else Dimens.cardPadding).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isHere) Icon(painterResource(R.drawable.ic_location), contentDescription = null, Modifier.size(20.dp), tint = colors.rain)
            Column(Modifier.weight(1f)) {
                FittingTitle(name, MaterialTheme.typography.titleSmall.copy(color = colors.textPrimary), smallest = 12.sp)
                details?.let { WholeWords(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall) }
            }
            item.condition?.let {
                Icon(
                    painterResource(it.icon(item.isDay)), stringResource(it.label), Modifier.size(22.dp),
                    tint = when (it.accent) {
                        Accent.Rain -> colors.rain
                        Accent.Sun -> colors.temperature
                        Accent.Neutral -> colors.textSecondary
                    },
                )
            }
            // As wide as two digits and a sign, so that the symbols stand below each other.
            item.temperature?.let { Text(it, Modifier.widthIn(min = 38.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium) }
        }
        if (hasHandle) {
            Box(handle.width(Dimens.touchTarget).heightIn(min = 64.dp), Alignment.Center) {
                Icon(painterResource(R.drawable.ic_drag), contentDescription = null, Modifier.size(20.dp), tint = colors.textTertiary)
            }
        }
    }
}

/** Stands where the current location will be. */
@Composable
private fun FindPhoneCard(isAllowed: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.colors.surface).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = Dimens.cardPadding, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_location), contentDescription = null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.place_current), style = MaterialTheme.typography.titleSmall)
            val action = if (isAllowed) R.string.places_find_phone_again else R.string.places_find_phone
            Text(stringResource(action), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** What cannot be seen: how a place is deleted. */
@Composable
private fun Hint(isMovable: Boolean, modifier: Modifier) {
    val delete = stringResource(R.string.places_hint_delete)
    Text(
        if (isMovable) stringResource(R.string.places_hint_order, delete) else delete,
        modifier.fillMaxWidth().padding(vertical = 8.dp), color = AppTheme.colors.textTertiary, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelMedium,
    )
}

/** Above the first row and below the last one. */
private val TOP = 12.dp
