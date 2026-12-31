package io.github.handsomevictor.weather.ui.globe

import androidx.annotation.StringRes
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.ui.components.fittingSize
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens

@get:StringRes
private val GlobeLayer.label: Int
    get() = when (this) {
        GlobeLayer.Temperature -> R.string.globe_layer_temperature
        GlobeLayer.Precipitation -> R.string.globe_layer_precipitation
    }

/**
 * What the colours on the globe show. Always in one line, because a second one takes its room from the globe. With a large font on a
 * small phone, the letters are as large as they can be there, but never smaller than without the larger font.
 */
@Composable
internal fun LayerChoice(selected: GlobeLayer, onSelect: (GlobeLayer) -> Unit, modifier: Modifier = Modifier) {
    val names = GlobeLayer.entries.map { stringResource(it.label) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        fun room(padding: Dp) = constraints.maxWidth - with(density) { (padding * (2 * names.size) + SPACE * (names.size - 1)).roundToPx() }
        fun width(size: TextUnit) = names.sumOf { measurer.measure(it, style.copy(fontSize = size), softWrap = false).size.width }
        val isNarrow = width(style.fontSize) > room(padding = 16.dp)
        val padding = if (isNarrow) 10.dp else 16.dp
        val size = when {
            isNarrow -> fittingSize(style.fontSize, smallest = with(density) { style.fontSize.value.dp.toSp() }, room(padding), ::width)
            else -> style.fontSize
        }
        Row(Modifier.selectableGroup(), Arrangement.spacedBy(SPACE)) {
            GlobeLayer.entries.forEachIndexed { index, layer ->
                LayerChip(names[index], layer == selected, style.copy(fontSize = size), padding) { onSelect(layer) }
            }
        }
    }
}

private val SPACE = 8.dp

/** 40 dp to look at, 48 dp to touch. It lies on the globe, so it has a surface of its own. */
@Composable
private fun LayerChip(text: String, isSelected: Boolean, style: TextStyle, padding: Dp, onClick: () -> Unit) {
    val colors = AppTheme.colors
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val surface by animateColorAsState(if (isSelected) colors.rain else colors.surface, fade)
    val content by animateColorAsState(if (isSelected) MaterialTheme.colorScheme.onPrimary else colors.textPrimary, fade)
    Box(
        Modifier.heightIn(min = Dimens.touchTarget).clip(CircleShape).selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp).background(surface, CircleShape)
            .border(1.dp, if (isSelected) surface else colors.divider, CircleShape)
            .heightIn(min = 40.dp).padding(horizontal = padding, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = content, style = style, softWrap = false)
    }
}

/** Only when the user has left the first view. */
@Composable
internal fun HomeButton(isVisible: MutableTransitionState<Boolean>, onClick: () -> Unit) {
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val grow = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val description = stringResource(R.string.globe_home)
    // The room of the button is always the same.
    Box(Modifier.size(Dimens.touchTarget)) {
        AnimatedVisibility(isVisible, enter = fadeIn(fade) + scaleIn(grow, 0.8f), exit = fadeOut(fade) + scaleOut(grow, 0.8f)) {
            Box(
                Modifier.size(Dimens.touchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = description }
                    .padding(2.dp).background(AppTheme.colors.surface, CircleShape).border(1.dp, AppTheme.colors.divider, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_location), contentDescription = null, Modifier.size(20.dp), AppTheme.colors.textPrimary)
            }
        }
    }
}
