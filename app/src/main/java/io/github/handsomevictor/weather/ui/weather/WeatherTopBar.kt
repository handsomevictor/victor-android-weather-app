package io.github.handsomevictor.weather.ui.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.AppLanguage
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.weather.sky.LocalOnSky
import kotlin.math.abs

/** The buttons, and one dot for every place. They stand still above the pages, which leave room for them. */
@Composable
internal fun WeatherTopBar(pager: PagerState, onOpenPlaces: () -> Unit) {
    val lines = rememberFirstLines()
    val ink = LocalOnSky.current?.text ?: AppTheme.colors.textPrimary
    val buttonsTop = with(LocalDensity.current) { ((usualHeight(lines) - Dimens.touchTarget.roundToPx()) / 2).toDp() }
    Box(Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(besideCamera).semantics { isTraversalGroup = true; traversalIndex = READ_BUTTONS }) {
        if (pager.pageCount > 1) Dots(pager, Modifier.padding(start = Dimens.pagePadding, top = (ABOVE_NAME - DOT) / 2))
        // The visible circle ends where the cards end.
        Row(Modifier.align(Alignment.TopEnd).padding(top = ABOVE_NAME + buttonsTop, end = Dimens.pagePadding - CIRCLE_MARGIN)) {
            val context = LocalContext.current
            RoundButton(stringResource(R.string.places_add), onOpenPlaces) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(20.dp), tint = ink)
            }
            RoundButton(stringResource(R.string.language_button), onClick = { AppLanguage.other(context).apply(context) }) {
                Text(stringResource(R.string.language_short), color = ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The long dot is the place that is open. It moves with the finger, and only the drawing changes then. */
@Composable
private fun Dots(pager: PagerState, modifier: Modifier) {
    // Not the resources: they stay the same object in every language, and the description would stay in the old one.
    val description = stringResource(R.string.places_position)
    val sky = LocalOnSky.current
    val open = sky?.text ?: AppTheme.colors.textPrimary
    val other = sky?.dot ?: AppTheme.colors.textTertiary
    val count = pager.pageCount
    Spacer(
        modifier.size((DOT + DOT_GAP) * (count - 1) + LONG_DOT, DOT)
            .semantics { contentDescription = description.format(pager.currentPage + 1, count) }
            .drawBehind {
                val position = pager.currentPage + pager.currentPageOffsetFraction
                var left = 0f
                for (place in 0 until count) {
                    val openness = (1 - abs(place - position)).coerceAtLeast(0f)
                    val width = lerp(DOT.toPx(), LONG_DOT.toPx(), openness)
                    drawRoundRect(lerp(other, open, openness), Offset(left, 0f), Size(width, size.height), CornerRadius(size.height / 2))
                    left += width + DOT_GAP.toPx()
                }
            },
    )
}

/** 44 dp to look at, 48 dp to touch. */
@Composable
private fun RoundButton(description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(Dimens.touchTarget).clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(CIRCLE_MARGIN).background(LocalOnSky.current?.button ?: AppTheme.colors.surface, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // The description says it all. Without this, a screen reader also reads the "EN" on the button.
        Box(Modifier.clearAndSetSemantics {}) { content() }
    }
}

internal val BUTTONS_WIDTH = Dimens.touchTarget * 2
private val CIRCLE_MARGIN = 2.dp
private val DOT = 6.dp
private val LONG_DOT = 14.dp
private val DOT_GAP = 5.dp
