package io.github.handsomevictor.weather.ui.climate

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.PlaceText
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The places on the page. A tap on one changes it, and up to three can stand side by side. */
@Composable
internal fun PlaceChips(
    places: List<PlaceChip>,
    canAdd: Boolean,
    onChange: (PlaceChip) -> Unit,
    onRemove: (PlaceChip) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (chip in places) {
            val change = stringResource(R.string.climate_change_place, chip.key.name)
            Pill(
                change, onClick = { onChange(chip) }, PaddingValues(horizontal = 14.dp, vertical = PILL_PADDING),
                trailing = { if (places.size > 1) RemoveButton(chip.key.name) { onRemove(chip) } },
            ) {
                chip.key.slot?.let { PlaceMark(it) }
                PlaceText(chip.key.name, MaterialTheme.typography.labelLarge)
            }
        }
        if (canAdd) {
            Pill(stringResource(R.string.climate_add_place_description), onAdd, PaddingValues(10.dp, PILL_PADDING, 14.dp, PILL_PADDING)) {
                val color = AppTheme.colors.rain
                Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp), tint = color)
                WholeWords(stringResource(R.string.climate_add_place), color = color, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val PILL_EDGE = 4.dp

/** With 8 dp between the text and the edge that one can see, also when a name needs several lines. */
private val PILL_PADDING = PILL_EDGE + 8.dp

/** Round for one line. A higher one has the same corners: rounder ones would cut off the first and the last line. */
private val PILL_SHAPE = RoundedCornerShape(20.dp)

/** A round button that looks 40 dp high and can be touched on 48 dp. It grows with its text. */
@Composable
private fun Pill(
    description: String,
    onClick: () -> Unit,
    padding: PaddingValues,
    trailing: @Composable () -> Unit = {},
    content: @Composable RowScope.() -> Unit,
) {
    val taps = remember { MutableInteractionSource() }
    Box(contentAlignment = Alignment.Center) {
        val color = AppTheme.colors.surface
        Box(Modifier.matchParentSize().padding(vertical = PILL_EDGE).clip(PILL_SHAPE).background(color).indication(taps, ripple()))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f, fill = false).heightIn(min = Dimens.touchTarget)
                    .clickable(taps, indication = null, role = Role.Button, onClick = onClick)
                    .clearAndSetSemantics { contentDescription = description }.padding(padding),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content,
            )
            trailing()
        }
    }
}

@Composable
private fun RemoveButton(name: String, onClick: () -> Unit) {
    val description = stringResource(R.string.climate_remove_place, name)
    val taps = remember { MutableInteractionSource() }
    Box(
        Modifier.size(Dimens.touchTarget).semantics { contentDescription = description }
            .clickable(taps, ripple(bounded = false, radius = 18.dp), role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_close), null, Modifier.size(16.dp), tint = AppTheme.colors.textSecondary) }
}

/**
 * The whole year, and beside it the twelve months in a row that scrolls. All months are as wide as the widest
 * name, so that the chosen one is in the middle from the first frame on.
 *
 * @param month from 1 to 12. It stays in view while the whole year is shown.
 */
@Composable
internal fun MonthChips(month: Int, isYear: Boolean, onMonth: (Int) -> Unit, onYear: () -> Unit, modifier: Modifier = Modifier) {
    val names = stringArrayResource(R.array.climate_months_short).toList()
    val spoken = stringArrayResource(R.array.climate_months)
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    Row(modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        Choice(
            stringResource(R.string.climate_whole_year), stringResource(R.string.climate_whole_year_description), isYear, onYear,
            Modifier.padding(start = Dimens.pagePadding, end = 8.dp),
        )
        BoxWithConstraints(Modifier.weight(1f)) {
            val width = remember(names, style, measurer, density) {
                with(density) { names.maxOf { measurer.measure(it, style, density = density).size.width }.toDp() } + CHIP_PADDING * 2
            }.coerceAtLeast(Dimens.touchTarget)
            val left = (width + CHIP_GAP) * (month - 1) - (maxWidth - width) / 2
            val target = with(density) { left.roundToPx() }.coerceAtLeast(0)
            val scroll = rememberScrollState(initial = target)
            KeepInTheMiddle(scroll, target)
            Row(
                Modifier.horizontalScroll(scroll, flingBehavior = rememberSmoothFling()).padding(end = Dimens.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(CHIP_GAP),
            ) {
                names.forEachIndexed { index, name ->
                    Choice(name, spoken[index], isChosen = !isYear && month == index + 1, onChoose = { onMonth(index + 1) }, width = width)
                }
            }
        }
    }
}

/**
 * Moves the chosen month to the middle. Not with [ScrollState.animateScrollTo]: as long as that moves, a tap only
 * stops it, and someone who taps quickly from month to month would lose every second tap.
 */
@Composable
private fun KeepInTheMiddle(scroll: ScrollState, target: Int) {
    if (LocalReduceMotion.current) {
        // Not a LaunchedEffect: the row has to move in the same frame in which the numbers change.
        DisposableEffect(target) {
            scroll.dispatchRawDelta((target - scroll.value).toFloat())
            onDispose {}
        }
        return
    }
    val motion = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val position = remember { Animatable(target.toFloat()) }
    LaunchedEffect(target) {
        // A finger may have moved the row since the last time.
        if (abs(position.value - scroll.value) > 1) position.snapTo(scroll.value.toFloat())
        val moving = launch {
            position.animateTo(minOf(target, scroll.maxValue).toFloat(), motion) { scroll.dispatchRawDelta(value - scroll.value) }
        }
        snapshotFlow { scroll.isScrollInProgress }.first { it }
        moving.cancel()
    }
}

/** Looks 36 dp high, and can be touched on 48 dp. @param width of what is visible. Otherwise as wide as the text needs. */
@Composable
private fun Choice(
    text: String,
    description: String,
    isChosen: Boolean,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
) {
    val colors = AppTheme.colors
    val taps = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = Dimens.touchTarget).widthIn(min = Dimens.touchTarget)
            .selectable(isChosen, taps, indication = null, role = Role.RadioButton, onClick = onChoose)
            .clearAndSetSemantics { contentDescription = description },
        Alignment.Center,
    ) {
        Box(
            (if (width == null) Modifier else Modifier.width(width)).heightIn(min = 36.dp).clip(CircleShape)
                .background(if (isChosen) colors.rain else colors.surface).indication(taps, ripple())
                .padding(horizontal = if (width == null) CHIP_PADDING else 0.dp, vertical = 6.dp),
            Alignment.Center,
        ) {
            Text(
                text, color = if (isChosen) MaterialTheme.colorScheme.onPrimary else colors.textSecondary,
                style = MaterialTheme.typography.labelLarge, fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                softWrap = false,
            )
        }
    }
}

private val CHIP_PADDING = 14.dp
private val CHIP_GAP = 6.dp
