package io.github.handsomevictor.weather.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.components.FittingTitle
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens

/**
 * The labels grow with the font of the phone, but not further. Larger ones would be wider than their quarter of a small phone:
 * "出行气候" would break in the middle, and each label would have a size of its own. The bar also stays lower.
 */
private const val LARGEST_LABELS = 1.6f

/** @param news a tab with something new in it. It gets a dot. */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, news: Tab? = null) {
    Column(modifier.background(AppTheme.colors.navBar)) {
        HorizontalDivider(thickness = 1.dp, color = AppTheme.colors.divider)
        Row(
            // Not above the keyboard: there the page needs the room.
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .selectableGroup(),
        ) {
            Tab.entries.forEach { tab -> Item(tab, tab == selected, hasNews = tab == news) { onSelect(tab) } }
        }
    }
}

@Composable
private fun RowScope.Item(tab: Tab, selected: Boolean, hasNews: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(
        targetValue = if (selected) AppTheme.colors.rain else AppTheme.colors.textSecondary,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tab color",
    )
    Column(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = Dimens.navBarHeight)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(top = 10.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Top),
    ) {
        Box {
            // The label below says the same, so the icon has no description of its own.
            Icon(painterResource(tab.icon), contentDescription = null, modifier = Modifier.size(22.dp), tint = color)
            if (hasNews) NewsDot(Modifier.align(Alignment.TopEnd))
        }
        val phone = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(phone.density, phone.fontScale.coerceAtMost(LARGEST_LABELS))) {
            // For phones with a wide font of their own.
            FittingTitle(
                text = stringResource(tab.label),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = color,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                ),
                smallest = 8.sp,
            )
        }
    }
}

/** With a gap to the lines of the icon, so that it is not a part of them. */
@Composable
private fun NewsDot(modifier: Modifier) {
    val description = stringResource(R.string.tab_news)
    Box(
        modifier.offset(x = 4.dp, y = (-3).dp).background(AppTheme.colors.navBar, CircleShape).padding(2.dp).size(8.dp)
            .background(AppTheme.colors.rain, CircleShape).semantics { contentDescription = description },
    )
}
