package io.github.handsomevictor.weather.ui.widgets

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.ui.components.ChoiceCard
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.SwitchRow
import io.github.handsomevictor.weather.ui.components.rememberPermissionQuestion
import io.github.handsomevictor.weather.ui.components.textLocale
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.widget.WidgetKind
import io.github.handsomevictor.weather.work.RefreshOutcome
import io.github.handsomevictor.weather.work.RefreshTrigger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun WidgetSettingsScreen(onBack: () -> Unit, model: WidgetSettingsViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    SettingsPage(stringResource(R.string.widgets_title), onBack) {
        SettingsCard(stringResource(R.string.widgets_add)) {
            WidgetKind.entries.forEach { kind ->
                SettingsRow(stringResource(kind.label), stringResource(kind.description), onClick = { model.addToHomeScreen(kind) }) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
                }
            }
        }
        SettingsCard(stringResource(R.string.widgets_look)) {
            SwitchRow(
                title = stringResource(R.string.widgets_system_colors),
                text = stringResource(R.string.widgets_system_colors_text),
                checked = state?.systemColors == true,
                onChange = model::setSystemColors,
            )
        }
        IntervalCard(model)
        KeepUpdatedCard(model::onLocationAllowed)
        RefreshLogCard(state?.refreshes.orEmpty())
    }
}

@Composable
private fun IntervalCard(model: WidgetSettingsViewModel) {
    val interval by model.interval.collectAsStateWithLifecycle()
    ChoiceCard(
        R.string.widgets_interval, RefreshInterval.entries, interval, { it.label }, model::setInterval,
        note = R.string.widgets_interval_note,
    )
}

/** What the phone has to allow so that the widgets are right while the app is closed. Every line says why. */
@Composable
private fun KeepUpdatedCard(onLocationAllowed: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    // The user comes back from the settings of the phone with other answers.
    var access by remember { mutableStateOf(context.access()) }
    LifecycleResumeEffect(Unit) {
        access = context.access()
        onPauseOrDispose {}
    }
    val askForLocation = rememberPermissionQuestion(Manifest.permission.ACCESS_COARSE_LOCATION) { isGranted ->
        access = context.access()
        if (isGranted) onLocationAllowed()
    }
    val askForBackground = rememberPermissionQuestion(Manifest.permission.ACCESS_BACKGROUND_LOCATION) { access = context.access() }
    // The name that this phone gives to the choice that the user has to look for.
    val always = remember(LocalConfiguration.current) { context.packageManager.backgroundPermissionOptionLabel.toString() }

    SettingsCard(stringResource(R.string.widgets_keep_updated)) {
        PermissionRow(
            title = stringResource(R.string.widgets_location), text = stringResource(R.string.widgets_location_text),
            done = access.location, onClick = askForLocation,
        )
        PermissionRow(
            title = stringResource(R.string.widgets_background), text = stringResource(R.string.widgets_background_text, always),
            done = access.background,
            // Android ignores the second question before the first one is answered with yes.
            onClick = if (access.location) askForBackground else askForLocation,
        )
        PermissionRow(
            title = stringResource(R.string.widgets_battery), text = stringResource(R.string.widgets_battery_text),
            done = access.battery, onClick = { context.askForBattery() },
        )
    }
}

@Composable
private fun PermissionRow(title: String, text: String, done: Boolean, onClick: () -> Unit) {
    SettingsRow(title, text, onClick.takeUnless { done }) {
        if (done) {
            Icon(painterResource(R.drawable.ic_check), stringResource(R.string.widgets_allowed), Modifier.size(20.dp), tint = AppTheme.colors.rain)
        } else {
            Text(stringResource(R.string.widgets_allow), color = AppTheme.colors.rain, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun RefreshLogCard(refreshes: List<LoggedRefresh>) {
    SettingsCard(stringResource(R.string.widgets_log)) {
        if (refreshes.isEmpty()) {
            Text(
                stringResource(R.string.widgets_log_empty), Modifier.padding(horizontal = Dimens.cardPadding, vertical = 8.dp),
                color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall,
            )
        }
        val format = DateTimeFormatter.ofPattern(stringResource(R.string.widgets_log_time), LocalResources.current.textLocale)
        refreshes.forEach { refresh ->
            SettingsRow(title = refresh.time.local(format), text = refresh.trigger?.let { stringResource(it.label) }) {
                val outcome = refresh.outcome ?: return@SettingsRow
                Text(
                    text = stringResource(outcome.label),
                    color = if (outcome.succeeded) AppTheme.colors.textSecondary else AppTheme.colors.textPrimary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private fun Instant.local(format: DateTimeFormatter): String = format.format(atZone(ZoneId.systemDefault()))

private data class Access(val location: Boolean, val background: Boolean, val battery: Boolean)

private fun Context.access(): Access {
    fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    return Access(
        location = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        background = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
        battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
    )
}

/** Some manufacturers have removed the direct question. The list of all apps is always there. */
@SuppressLint("BatteryLife") // The app is not on Google Play, and it only asks when the user taps on the line that explains it.
internal fun Context.askForBattery() {
    try {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri()))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

@get:StringRes
private val RefreshInterval.label: Int
    get() = when (this) {
        RefreshInterval.HalfHour -> R.string.widgets_half_hour
        RefreshInterval.Hour -> R.string.widgets_hour
        RefreshInterval.TwoHours -> R.string.widgets_two_hours
    }

@get:StringRes
private val RefreshTrigger.label: Int
    get() = when (this) {
        RefreshTrigger.Hourly -> R.string.trigger_hourly
        RefreshTrigger.BeforeRain -> R.string.trigger_before_rain
        RefreshTrigger.Reconnected -> R.string.trigger_reconnected
        RefreshTrigger.WidgetAdded -> R.string.trigger_widget_added
        RefreshTrigger.AppOpened -> R.string.trigger_app_opened
        RefreshTrigger.Pulled -> R.string.trigger_pulled
    }

@get:StringRes
private val RefreshOutcome.label: Int
    get() = when (this) {
        RefreshOutcome.Updated -> R.string.outcome_updated
        RefreshOutcome.StillFresh -> R.string.outcome_still_fresh
        RefreshOutcome.NoPlace -> R.string.outcome_no_place
        RefreshOutcome.NoConnection -> R.string.failure_no_connection
        RefreshOutcome.Unreachable -> R.string.failure_unreachable
        RefreshOutcome.SourceError -> R.string.failure_source_error
        RefreshOutcome.Paused -> R.string.failure_paused
        RefreshOutcome.UnreadableAnswer -> R.string.failure_unreadable
    }
