package io.github.handsomevictor.weather.ui.alerts

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.AlertCoverage
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.data.repo.CheckInterval
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.notify.notificationSettings
import io.github.handsomevictor.weather.ui.components.AppDialog
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.SwitchRow
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.navigation.AlertDiagnosticsRoute
import io.github.handsomevictor.weather.ui.navigation.AlertHistoryRoute
import io.github.handsomevictor.weather.ui.navigation.AlertSettingsRoute
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.widgets.askForBattery

/** What the user can do on the page. */
interface AlertSettingsActions {
    fun setOn(on: Boolean)
    fun setOn(place: Place, on: Boolean)
    fun setMinimumLevel(level: AlertLevel)
    fun setInterval(interval: CheckInterval)
}

/** The lines on the first page of the settings. */
@Composable
fun AlertSettingsCard(onOpen: (NavKey) -> Unit) {
    SettingsCard(stringResource(R.string.alerts_title)) {
        SettingsRow(
            stringResource(R.string.alerts_official), stringResource(R.string.alerts_row_text), onClick = { onOpen(AlertSettingsRoute) },
        ) { Chevron() }
        SettingsRow(
            stringResource(R.string.alerts_history), stringResource(R.string.alerts_history_text, AlertDiagnostics.DETECTIONS),
            onClick = { onOpen(AlertHistoryRoute) },
        ) { Chevron() }
    }
}

@Composable
fun AlertSettingsScreen(onBack: () -> Unit, onOpen: (NavKey) -> Unit, model: AlertSettingsViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val access by rememberPhoneAccess(model::onPhoneChanged)
    AlertSettingsScreen(state, access, model, onBack, onOpen)
}

/** @param state null for a moment, until the settings are read. */
@Composable
fun AlertSettingsScreen(
    state: AlertSettingsState?, access: PhoneAccess, actions: AlertSettingsActions, onBack: () -> Unit, onOpen: (NavKey) -> Unit,
) {
    SettingsPage(stringResource(R.string.alerts_title), onBack) {
        if (state == null) return@SettingsPage
        Column {
            SwitchCard(state, access, actions)
            Reveal(state.choices.isOn) {
                // The gap belongs to what is revealed, so that nothing jumps at the end.
                Column(Modifier.padding(top = Dimens.cardGap), Arrangement.spacedBy(Dimens.cardGap)) {
                    PlacesCard(state, actions)
                    LevelCard(state.choices.minimumLevel, actions::setMinimumLevel)
                    IntervalCard(state.choices.interval, actions::setInterval)
                }
            }
        }
        ReliableCard(access, onOpen)
    }
}

@Composable
private fun SwitchCard(state: AlertSettingsState, access: PhoneAccess, actions: AlertSettingsActions) {
    val context = LocalContext.current
    val ask = rememberNotificationQuestion()
    var isExplaining by rememberSaveable { mutableStateOf(false) }
    SettingsCard(stringResource(R.string.alerts_official)) {
        SwitchRow(
            title = stringResource(R.string.alerts_switch), text = stringResource(R.string.alerts_switch_text),
            checked = state.choices.isOn,
            onChange = { on ->
                actions.setOn(on)
                isExplaining = on && !access.notifications
            },
        )
        Reveal(state.choices.isOn && !access.notifications) {
            SettingsRow(stringResource(R.string.alerts_permission_missing), stringResource(R.string.alerts_permission_missing_text), ask) {
                ActionLabel(R.string.alerts_allow)
            }
        }
        val blocked = access.blocked.filter { it.level >= state.choices.minimumLevel }
        Reveal(state.choices.isOn && access.notifications && blocked.isNotEmpty()) {
            Column {
                for (channel in blocked) {
                    SettingsRow(
                        stringResource(R.string.alerts_channel_off, stringResource(channel.label)),
                        stringResource(R.string.alerts_channel_off_text),
                        onClick = { context.startActivity(context.notificationSettings(channel)) },
                    ) { ActionLabel(R.string.alerts_channel_open) }
                }
            }
        }
    }
    if (isExplaining) {
        PermissionDialog(onContinue = { isExplaining = false; ask() }, onLater = { isExplaining = false })
    }
}

/** Android asks only twice in total, so the user has to know why before it does. */
@Composable
private fun PermissionDialog(onContinue: () -> Unit, onLater: () -> Unit) = AppDialog(
    onDismissRequest = onLater,
    title = { Text(stringResource(R.string.alerts_permission_title)) },
    text = { Text(stringResource(R.string.alerts_permission_text)) },
    confirmButton = { TextButton(onContinue) { Text(stringResource(R.string.alerts_permission_continue)) } },
    dismissButton = { TextButton(onLater) { Text(stringResource(R.string.alerts_permission_later)) } },
)

@Composable
private fun PlacesCard(state: AlertSettingsState, actions: AlertSettingsActions) {
    val resources = LocalResources.current
    SettingsCard(stringResource(R.string.alerts_places)) {
        if (state.places.isEmpty()) Note(R.string.alerts_places_empty)
        for ((place, coverage) in state.places) {
            val name = resources.name(place).withBreaksInLongNames()
            SwitchRow(name, coverage?.let { stringResource(it.label) }, state.choices.isOnFor(place)) { actions.setOn(place, it) }
        }
    }
}

@Composable
private fun LevelCard(selected: AlertLevel, onSelect: (AlertLevel) -> Unit) {
    SettingsCard(stringResource(R.string.alerts_level), Modifier.selectableGroup()) {
        for (level in AlertLevel.entries) {
            val (title, text) = when (level) {
                AlertLevel.Yellow -> R.string.alerts_level_yellow to R.string.alerts_level_yellow_text
                AlertLevel.Orange -> R.string.alerts_level_orange to R.string.alerts_level_orange_text
                AlertLevel.Red -> R.string.alerts_level_red to R.string.alerts_level_red_text
            }
            OptionRow(stringResource(title), stringResource(text), level == selected) { onSelect(level) }
        }
    }
}

@Composable
private fun IntervalCard(selected: CheckInterval, onSelect: (CheckInterval) -> Unit) {
    SettingsCard(stringResource(R.string.alerts_interval)) {
        Column(Modifier.selectableGroup()) {
            for (interval in CheckInterval.entries) {
                val minutes = interval.duration.toMinutes().toInt()
                val title = pluralStringResource(R.plurals.alerts_minutes, minutes, minutes)
                OptionRow(title, null, interval == selected) { onSelect(interval) }
            }
        }
        Note(R.string.alerts_interval_text)
    }
}

@Composable
private fun ReliableCard(access: PhoneAccess, onOpen: (NavKey) -> Unit) {
    val context = LocalContext.current
    SettingsCard(stringResource(R.string.alerts_reliable)) {
        SettingsRow(
            stringResource(R.string.alerts_battery), stringResource(R.string.alerts_battery_text),
            onClick = { context.askForBattery() }.takeUnless { access.battery },
        ) {
            if (access.battery) Check(stringResource(R.string.alerts_allowed)) else ActionLabel(R.string.alerts_allow)
        }
        SettingsRow(
            stringResource(R.string.alerts_diagnostics), stringResource(R.string.alerts_diagnostics_text),
            onClick = { onOpen(AlertDiagnosticsRoute) },
        ) { Chevron() }
    }
}

@Composable
private fun OptionRow(title: String, text: String?, isSelected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().selectable(isSelected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = Dimens.touchTarget).padding(horizontal = Dimens.cardPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (text != null) Text(text, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        // The screen reader says it already.
        if (isSelected) Check(description = null)
    }
}

@Composable
private fun Check(description: String?) =
    Icon(painterResource(R.drawable.ic_check), description, Modifier.size(20.dp), tint = AppTheme.colors.rain)

/** A sentence inside of a card. */
@Composable
internal fun Note(@StringRes text: Int) = Note(stringResource(text))

@Composable
internal fun Note(text: String) = Text(
    text, Modifier.padding(horizontal = Dimens.cardPadding, vertical = 8.dp),
    color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall,
)

/** Says what a tap on the line does. */
@Composable
internal fun ActionLabel(@StringRes text: Int) =
    Text(stringResource(text), color = AppTheme.colors.rain, style = MaterialTheme.typography.labelLarge)

/** @param description for a screen reader, when the line alone does not say what it opens. */
@Composable
internal fun Chevron(description: String? = null) =
    Icon(painterResource(R.drawable.ic_chevron_right), description, Modifier.size(20.dp), tint = AppTheme.colors.textSecondary)

/** Something that comes and goes with a choice of the user. In one step when animations are removed. */
@Composable
internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    if (LocalReduceMotion.current) {
        if (visible) content()
        return
    }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible,
        enter = expandVertically(motion.defaultSpatialSpec(), Alignment.Top) + fadeIn(motion.defaultEffectsSpec()),
        exit = shrinkVertically(motion.defaultSpatialSpec(), Alignment.Top) + fadeOut(motion.fastEffectsSpec()),
    ) { content() }
}

@get:StringRes
private val AlertCoverage.label: Int
    get() = when (this) {
        AlertCoverage.Official -> R.string.alerts_coverage_official
        AlertCoverage.BestEffort -> R.string.alerts_coverage_best_effort
        AlertCoverage.None -> R.string.alert_no_coverage
    }
