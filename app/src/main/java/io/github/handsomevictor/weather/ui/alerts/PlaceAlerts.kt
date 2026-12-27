package io.github.handsomevictor.weather.ui.alerts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.ui.StartPictureUntil
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.theme.AlertColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/**
 * @param at the alerts by the id of the place, because two places at one grid point can have different ones. A place is missing as long as
 * nothing is known about it.
 */
@Immutable
data class PlaceAlertsState(val at: Map<Long, List<Alert>>, val now: Instant)

@HiltViewModel
class PlaceAlertsViewModel @Inject constructor(places: PlaceRepository, alerts: AlertRepository, clock: Clock) : ViewModel() {
    /** Null until the database has answered. Goes on while another page is open, so that nothing is old when the user comes back. */
    val state: StateFlow<PlaceAlertsState?> = places.all.distinctUntilChanged()
        .flatMapLatest { all ->
            val lists = all.map { place -> alerts.active(place).map { place.id to it } }
            if (lists.isEmpty()) flowOf(emptyMap()) else combine(lists) { it.toMap() }
        }
        .combine(clock.minutes(), ::PlaceAlertsState)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)
}

private class Alerts(val state: PlaceAlertsState?, val onOpen: (String) -> Unit)

private val LocalAlerts = compositionLocalOf { Alerts(null) {} }

/**
 * Around the pages of the places. It waits some milliseconds for the saved alerts, so that they are in the first frame of a page
 * and do not push it down later.
 *
 * @param onOpen gets the id of the alert, for AlertRoute.
 */
@Composable
fun WithPlaceAlerts(onOpen: (String) -> Unit, model: PlaceAlertsViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    WithPlaceAlerts(state, onOpen, content)
}

@Composable
fun WithPlaceAlerts(state: PlaceAlertsState?, onOpen: (String) -> Unit, content: @Composable () -> Unit) {
    // The weather is more important than a page that stands still.
    var isLate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LONGEST_WAIT_MILLIS)
        isLate = true
    }
    val isThere = state != null || isLate
    StartPictureUntil(isThere)
    if (!isThere) return
    CompositionLocalProvider(LocalAlerts provides Alerts(state, onOpen), content)
}

/**
 * The alerts of a place at the top of its page, the most serious first, with a gap below each of them. Takes no room when there
 * is none. Shows nothing outside of [WithPlaceAlerts].
 */
@Composable
fun PlaceAlerts(place: Place, modifier: Modifier = Modifier) {
    val alerts = LocalAlerts.current
    // The place was deleted, and its page is still there for a moment: until then the cards stay as they are.
    val last = remember { LastAlerts() }
    alerts.state?.at?.get(place.id)?.let { last.shown = it }
    AlertCards(last.shown, alerts.state?.now ?: Instant.EPOCH, place.zone, alerts.onOpen, modifier)
}

private class LastAlerts(var shown: List<Alert> = emptyList())

private const val LONGEST_WAIT_MILLIS = 300L

@Composable
fun AlertCards(alerts: List<Alert>, now: Instant, zone: ZoneId, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val cards = @Composable { shown: List<Alert> ->
        Column {
            for (alert in shown) {
                key(alert.id) { AlertCard(alert, now, zone, { onOpen(alert.id) }, Modifier.padding(bottom = Dimens.cardGap)) }
            }
        }
    }
    if (LocalReduceMotion.current) return Box(modifier) { cards(alerts) }
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = alerts,
        modifier = modifier,
        transitionSpec = {
            // The old cards fade out on top of the new ones. So a card that is in both stays as it is.
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = fadeOut(motion.defaultEffectsSpec()),
                targetContentZIndex = -1f,
                sizeTransform = SizeTransform { _, _ -> motion.defaultSpatialSpec() },
            )
        },
        label = "alerts",
        contentKey = { shown -> shown.map { it.id } },
    ) { cards(it) }
}

/** The whole card is the button. Its level is written, the colour only repeats it. */
@Composable
private fun AlertCard(alert: Alert, now: Instant, zone: ZoneId, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val colors = alert.level.colors
    val style = MaterialTheme.typography.bodySmall.copy(color = colors.text, fontWeight = FontWeight.Medium)
    val details = @Composable { Text(stringResource(R.string.alert_details), style = style) }
    // Beside the text there would be no room for its longest word.
    val isTextLarge = LocalDensity.current.fontScale > 1.3f
    Row(
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = Dimens.touchTarget).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, Modifier.size(16.dp), tint = colors.text)
        Column(Modifier.weight(1f)) {
            OneOrTwoLines(
                first = resources.alertTitle(alert),
                second = resources.alertTimeAndNote(alert, now, zone),
                style = style,
            )
            if (isTextLarge) details()
        }
        if (!isTextLarge) details()
    }
}

/** Two texts with a dot between them. When there is no room, the second one is below the first, without the dot. */
@Composable
private fun OneOrTwoLines(first: String, second: String, style: TextStyle) = Layout(
    content = {
        WholeWords(first, style = style)
        Text(stringResource(R.string.alert_dot), Modifier.clearAndSetSemantics {}, style = style)
        WholeWords(second, style = style)
    },
) { parts, constraints ->
    val texts = parts.map { it.measure(constraints.copy(minWidth = 0)) }
    val (start, dot, end) = texts
    val gap = 4.dp.roundToPx()
    val oneLine = start.width + dot.width + end.width + 2 * gap
    if (oneLine <= constraints.maxWidth) {
        // On one base line: a text with Chinese characters is higher than the dot.
        val base = texts.maxOf { it[FirstBaseline] }
        layout(oneLine, texts.maxOf { base - it[FirstBaseline] + it.height }) {
            start.placeRelative(0, base - start[FirstBaseline])
            dot.placeRelative(start.width + gap, base - dot[FirstBaseline])
            end.placeRelative(oneLine - end.width, base - end[FirstBaseline])
        }
    } else {
        layout(maxOf(start.width, end.width), start.height + end.height) {
            start.placeRelative(0, 0)
            end.placeRelative(0, start.height)
        }
    }
}

internal val AlertLevel.colors: AlertColors
    @Composable get() = when (this) {
        AlertLevel.Red -> AppTheme.colors.alertRed
        AlertLevel.Orange -> AppTheme.colors.alertOrange
        AlertLevel.Yellow -> AppTheme.colors.alertYellow
    }
