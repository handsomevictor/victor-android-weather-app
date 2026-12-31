package io.github.handsomevictor.weather.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle
import kotlin.math.max

/**
 * A page of the settings: a title and cards below it. [onBack] is null on the first page of a tab. @param above the first cards of a
 * page that changes the size of the letters. They grow upwards, and [content] stays where it is.
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: (() -> Unit)?,
    above: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val upperPart = remember { UpperPart() }
    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().growsUpwards(upperPart, scroll)
            .verticalScroll(scroll, flingBehavior = rememberSmoothFling()).padding(Dimens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.cardGap),
    ) {
        Column(Modifier.isUpperPart(upperPart), verticalArrangement = Arrangement.spacedBy(Dimens.cardGap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    // The arrow lines up with the cards, its touch area reaches over the edge.
                    IconButton(onClick = onBack, Modifier.offset(x = (-13).dp).size(Dimens.touchTarget)) {
                        Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(22.dp))
                    }
                }
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            }
            above()
        }
        content()
    }
}

@Composable
fun SettingsCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(AppTheme.colors.surface).padding(vertical = 6.dp)) {
        Text(
            text = title,
            // Somebody who hears the page can jump from card to card.
            modifier = Modifier.padding(horizontal = Dimens.cardPadding, vertical = 8.dp).semantics { heading() },
            color = AppTheme.colors.textSecondary,
            style = MaterialTheme.typography.sectionTitle,
        )
        content()
    }
}

/** A card where exactly one option is selected. [note] is a sentence below them. */
@Composable
fun <T> ChoiceCard(
    @StringRes title: Int,
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    @StringRes note: Int? = null,
) {
    SettingsCard(stringResource(title), Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) }
                    .heightIn(min = Dimens.touchTarget)
                    .padding(horizontal = Dimens.cardPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(label(option)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (option == selected) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
                }
            }
        }
        if (note != null) {
            Text(
                stringResource(note), Modifier.padding(horizontal = Dimens.cardPadding, vertical = 6.dp),
                color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** One line of a card. The whole line can be tapped when there is an [onClick]. */
@Composable
fun SettingsRow(title: String, text: String? = null, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Line(title, text, if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick), trailing)
}

@Composable
fun SwitchRow(title: String, text: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Line(title, text, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        // The line itself is the switch, for the finger and for the screen reader.
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun Line(title: String, text: String?, modifier: Modifier, trailing: (@Composable () -> Unit)?) {
    TextWithEnd(
        modifier = Modifier.fillMaxWidth().then(modifier).heightIn(min = Dimens.touchTarget)
            .padding(horizontal = Dimens.cardPadding, vertical = 8.dp),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextWithDots(title, style = MaterialTheme.typography.bodyMedium)
                if (text != null) TextWithDots(text, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        },
        end = trailing ?: {},
    )
}

/** [end] is beside the text, or below it when it is long, or when a word of the text would have to be broken. */
@Composable
private fun TextWithEnd(text: @Composable () -> Unit, end: @Composable () -> Unit, modifier: Modifier) {
    Layout(listOf(text, end), modifier) { (texts, ends), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val endPlaceable = ends.singleOrNull()?.measure(loose)
        val gap = 12.dp.roundToPx()
        val besideEnd = constraints.maxWidth - (endPlaceable?.let { it.width + gap } ?: 0)
        val measurable = texts.single()
        val isBelow = measurable.minIntrinsicWidth(constraints.maxHeight) > besideEnd ||
            besideEnd < constraints.maxWidth / 2 && measurable.maxIntrinsicWidth(constraints.maxHeight) > besideEnd
        val textPlaceable = measurable.measure(loose.copy(maxWidth = if (isBelow) constraints.maxWidth else besideEnd))
        val space = 2.dp.roundToPx()
        val needed = if (isBelow) textPlaceable.height + space + endPlaceable!!.height else max(textPlaceable.height, endPlaceable?.height ?: 0)
        val height = constraints.constrainHeight(needed)
        layout(constraints.maxWidth, height) {
            if (isBelow) {
                val top = (height - needed) / 2
                textPlaceable.placeRelative(0, top)
                endPlaceable!!.placeRelative(0, top + textPlaceable.height + space)
            } else {
                textPlaceable.placeRelative(0, (height - textPlaceable.height) / 2)
                endPlaceable?.run { placeRelative(constraints.maxWidth - width, (height - this.height) / 2) }
            }
        }
    }
}
