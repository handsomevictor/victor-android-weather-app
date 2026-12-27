package io.github.handsomevictor.weather.ui.alerts

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.AlertDetection
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.data.repo.AlertFailure
import io.github.handsomevictor.weather.data.repo.AlertProvider
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.CheckRecord
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.filledButtonColors
import io.github.handsomevictor.weather.ui.components.textLocale
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.widgets.askForBattery
import io.github.handsomevictor.weather.work.FixedTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Shows whether the alerts arrive in time, with the numbers that the app has measured itself. */
@Composable
fun AlertDiagnosticsScreen(onBack: () -> Unit, onOpen: (NavKey) -> Unit, model: AlertDiagnosticsViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val access by rememberPhoneAccess(model::onPhoneChanged)
    AlertDiagnosticsScreen(state, access, model::sendTest, onBack, onOpen)
}

/** All times on this page are on the clock of the phone, because the phone does the checks. */
@Composable
fun AlertDiagnosticsScreen(
    state: DiagnosticsState?, access: PhoneAccess, onTest: () -> Unit, onBack: () -> Unit, onOpen: (NavKey) -> Unit,
) {
    SettingsPage(stringResource(R.string.diagnostics_title), onBack) {
        if (state == null) return@SettingsPage
        if (state.isLate) LateCard(access)
        StateCard(state, access)
        TestCard(state.hasPlace, access.notifications, onTest)
        DetectionsCard(state.diagnostics.detections, state.now, onOpen)
        ChecksCard(state.diagnostics.checks)
    }
}

@Composable
private fun LateCard(access: PhoneAccess) {
    val context = LocalContext.current
    SettingsCard(stringResource(R.string.diagnostics_attention)) {
        SettingsRow(stringResource(R.string.diagnostics_late), stringResource(R.string.diagnostics_late_text)) { WarningSign() }
        // The direct question shows nothing when it was already answered with yes. Then the page of the app has more settings.
        CardButton(R.string.diagnostics_battery) { if (access.battery) context.openAppDetails() else context.askForBattery() }
    }
}

private fun Context.openAppDetails() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))

@Composable
private fun CardButton(@StringRes text: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.padding(horizontal = Dimens.cardPadding, vertical = 6.dp), enabled, colors = filledButtonColors()) {
        Text(stringResource(text), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StateCard(state: DiagnosticsState, access: PhoneAccess) {
    val resources = LocalResources.current
    val diagnostics = state.diagnostics
    SettingsCard(stringResource(R.string.diagnostics_now)) {
        if (!state.isNeeded) Note(R.string.diagnostics_off)
        val lastSuccess = diagnostics.lastSuccess?.let { checkTime(it) } ?: stringResource(R.string.diagnostics_never)
        SettingsRow(stringResource(R.string.diagnostics_last_success), lastSuccess)
        SettingsRow(stringResource(R.string.diagnostics_interval), resources.interval(diagnostics))
        if (state.isNeeded) {
            val times = FixedTime.entries.joinToString(stringResource(R.string.alert_places_separator)) { it.time.toString() }
            SettingsRow(
                stringResource(R.string.diagnostics_exact, times),
                stringResource(if (access.exactAlarms) R.string.diagnostics_exact_on else R.string.diagnostics_exact_off),
            )
        }
        SourceRow(R.string.diagnostics_source_france, diagnostics.providerInFrance)
        SourceRow(R.string.diagnostics_source_elsewhere, diagnostics.providerElsewhere)
    }
}

@Composable
private fun SourceRow(@StringRes title: Int, provider: AlertProvider?) =
    SettingsRow(stringResource(title), stringResource(provider?.label ?: R.string.diagnostics_source_none))

@Composable
private fun TestCard(hasPlace: Boolean, isAllowed: Boolean, onTest: () -> Unit) {
    SettingsCard(stringResource(R.string.diagnostics_test)) {
        Note(
            when {
                !hasPlace -> R.string.diagnostics_test_no_place
                !isAllowed -> R.string.diagnostics_test_blocked
                else -> R.string.diagnostics_test_text
            },
        )
        CardButton(R.string.diagnostics_test_button, enabled = hasPlace && isAllowed, onTest)
    }
}

@Composable
private fun DetectionsCard(detections: List<AlertDetection>, now: Instant, onOpen: (NavKey) -> Unit) {
    val resources = LocalResources.current
    SettingsCard(stringResource(R.string.diagnostics_detections)) {
        if (detections.isEmpty()) Note(R.string.diagnostics_detections_empty)
        for (detection in detections) {
            // The same words as on the card.
            val what = detection.alert?.let(resources::phenomenon) ?: stringResource(detection.phenomenon.label)
            val title = stringResource(R.string.alert_title, stringResource(detection.level.label), what)
            val text = resources.lines(detection, now).joinToString("\n")
            SettingsRow(title, text, onClick = { onOpen(AlertRoute(detection.alertId)) }) { Chevron() }
        }
    }
}

@Composable
private fun ChecksCard(checks: List<CheckRecord>) {
    val resources = LocalResources.current
    SettingsCard(stringResource(R.string.diagnostics_checks)) {
        if (checks.isEmpty()) Note(R.string.diagnostics_checks_empty)
        for (check in checks) {
            val title = stringResource(R.string.diagnostics_check_title, checkTime(check.time), stringResource(check.outcome.label))
            SettingsRow(title, resources.lines(check).joinToString("\n")) { if (check.outcome is CheckOutcome.Failed) WarningSign() }
        }
    }
}

/** Why it was done, who has answered, and who has not. */
private fun Resources.lines(check: CheckRecord): List<String> {
    val failures = check.failures.map { (provider, failure) ->
        getString(R.string.diagnostics_failure_line, getString(provider.label), getString(failure.label))
    }
    return listOf(getString(check.reason.label)) + check.providers.map { getString(it.label) } + failures
}

/** Only to find the line quickly. The words say the same. */
@Composable
private fun WarningSign() =
    Icon(painterResource(R.drawable.ic_warning), contentDescription = null, Modifier.size(20.dp), tint = AppTheme.colors.temperature)

@Composable
private fun checkTime(time: Instant): String {
    val format = DateTimeFormatter.ofPattern(stringResource(R.string.diagnostics_time), LocalResources.current.textLocale)
    return format.format(time.atZone(ZoneId.systemDefault()))
}

private fun Resources.interval(diagnostics: AlertDiagnostics): String {
    val median = diagnostics.medianInterval
    val longest = diagnostics.longestInterval ?: Duration.ZERO
    return when {
        median != null -> getString(R.string.diagnostics_interval_value, duration(median), duration(longest))
        // The phone can have stopped the checks before the first one in the background.
        longest >= Duration.ofMinutes(1) -> getString(R.string.diagnostics_interval_longest, duration(longest))
        else -> getString(R.string.diagnostics_interval_none)
    }
}

/** Where something has happened, what, when, and how late the app was. */
private fun Resources.lines(detection: AlertDetection, now: Instant): List<String> {
    val area = shortArea(detection.areaName)
    // The user knows the own places. The area is a help, or all that is left when the place is not known any more.
    val where = names(detection.places).ifEmpty { area }
    val what = getString(R.string.diagnostics_detection_title, where, getString(detection.action.label))
    val official = detection.alert?.let { nameOfOneOfSeveral(it) }
    return listOfNotNull(
        if (official == null) what else getString(R.string.diagnostics_detection_title, what, official),
        area.takeIf { it != where },
        times(detection, now),
        detection.delay?.let { getString(R.string.diagnostics_delay, duration(it)) },
    ).map { it.withBreaksInLongNames() }
}

/**
 * What the issuer calls it, when the issuer can have several of the same kind for one place, as in the USA: a "Coastal Flood Watch" and
 * a "Coastal Flood Advisory". Null when it is already in the title.
 */
private fun Resources.nameOfOneOfSeveral(alert: Alert): String? =
    officialText(alert)?.event?.takeIf { alert.key.event.isNotEmpty() && it != phenomenon(alert) }

/**
 * An official area can be a list of thirty names. Here it has room for two lines: "Eastside; City of Seattle and 28 more". All of them
 * are on the page of the alert.
 */
internal fun Resources.shortArea(area: String): String {
    val names = area.split(';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (names.isEmpty()) return ""
    var width = 0
    val first = names.takeWhile { name -> width += name.width; width <= AREA_WIDTH }.ifEmpty { listOf(names.first().cut()) }
    val text = first.joinToString("; ")
    val rest = names.size - first.size
    return if (rest == 0) text else getString(R.string.diagnostics_area_more, text, rest)
}

private fun String.cut(): String {
    val fitting = take(indices.first { take(it + 1).width > AREA_WIDTH })
    return fitting.substringBeforeLast(' ').trimEnd(' ', ',', ':') + "…"
}

/** In small letters. A Chinese one is as wide as two of them. */
private val String.width: Int get() = length + count { Character.isIdeographic(it.code) }

/** With the words after it, this is less than two lines on a normal phone. */
private const val AREA_WIDTH = 64

private fun Resources.times(detection: AlertDetection, now: Instant): String {
    val zone = ZoneId.systemDefault()
    fun text(time: Instant): String = moment(time.atZone(zone), now.atZone(zone).toLocalDate())
    val published = text(detection.sourceTime)
    val detected = text(detection.detectedAt)
    // The notification goes away, and nobody is told. So there is no time, and "no notification" would sound like a mistake.
    if (detection.action == AlertAction.Over) return getString(R.string.diagnostics_detection_over, published, detected)
    val notified = detection.notifiedAt ?: return getString(R.string.diagnostics_detection_silent, published, detected)
    return getString(R.string.diagnostics_detection_times, published, detected, text(notified))
}

/** To the nearest minute. This page is there to find delays, and with the seconds cut off all of them would look shorter. */
private fun Resources.duration(duration: Duration): String {
    if (duration < Duration.ofMinutes(1)) return getString(R.string.duration_seconds, duration.seconds)
    val minutes = duration.plusSeconds(30).toMinutes()
    if (minutes < 60) return getString(R.string.duration_minutes, minutes)
    return getString(R.string.duration_hours, minutes / 60, minutes % 60)
}

@get:StringRes
private val AlertProvider.label: Int
    get() = when (this) {
        AlertProvider.VigilanceArchive -> R.string.provider_archive
        AlertProvider.VigilanceApi -> R.string.provider_api
        AlertProvider.PublicAlertServer -> R.string.provider_kde
    }

@get:StringRes
private val AlertAction.label: Int
    get() = when (this) {
        // Never in this list: it is about the notification, and the list is about what the sources say.
        AlertAction.New, AlertAction.Back -> R.string.diagnostics_action_new
        AlertAction.Raised -> R.string.diagnostics_action_raised
        AlertAction.Changed -> R.string.diagnostics_action_changed
        AlertAction.Over -> R.string.diagnostics_action_over
    }

@get:StringRes
private val CheckReason.label: Int
    get() = when (this) {
        CheckReason.Periodic -> R.string.check_periodic
        CheckReason.FixedTime -> R.string.check_fixed_time
        CheckReason.WidgetRefresh -> R.string.check_widget
        CheckReason.AppOpened -> R.string.check_app_opened
        CheckReason.PlacesChanged -> R.string.check_places
        CheckReason.Manual -> R.string.check_manual
    }

@get:StringRes
private val CheckOutcome.label: Int
    get() = when (this) {
        CheckOutcome.Updated -> R.string.check_updated
        CheckOutcome.Unchanged -> R.string.check_unchanged
        CheckOutcome.NothingToCheck -> R.string.check_nothing
        is CheckOutcome.Failed -> reason.label
    }

@get:StringRes
private val AlertFailure.label: Int
    get() = when (this) {
        AlertFailure.NoConnection -> R.string.check_no_connection
        AlertFailure.Unreachable -> R.string.check_unreachable
        AlertFailure.SourceError -> R.string.check_source_error
        AlertFailure.Paused -> R.string.check_paused
        AlertFailure.UnreadableAnswer -> R.string.check_unreadable
        AlertFailure.TooOld -> R.string.check_too_old
        AlertFailure.KeyRefused -> R.string.check_key_refused
    }
