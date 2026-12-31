package io.github.handsomevictor.weather.ui.alerts

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.AlertDetection
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SettingsRow
import io.github.handsomevictor.weather.ui.components.withBreaksInLongNames
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import java.time.Instant
import java.time.ZoneId

/** The last alerts at the places of the user, also those that are over. */
@Composable
fun AlertHistoryScreen(onBack: () -> Unit, onOpen: (NavKey) -> Unit, model: AlertHistoryViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    AlertHistoryScreen(state, onBack, onOpen)
}

/** @param state null for a moment, until the database has answered. All times are on the clock of the phone. */
@Composable
fun AlertHistoryScreen(state: AlertHistory?, onBack: () -> Unit, onOpen: (NavKey) -> Unit) {
    val resources = LocalResources.current
    SettingsPage(stringResource(R.string.alerts_history), onBack) {
        if (state == null) return@SettingsPage
        SettingsCard(stringResource(R.string.alerts_history_text, AlertDiagnostics.DETECTIONS)) {
            if (state.alerts.isEmpty()) Note(R.string.alerts_history_empty)
            for (detection in state.alerts) {
                // The same words as on the card.
                val what = detection.alert?.let(resources::phenomenon) ?: stringResource(detection.phenomenon.label)
                val title = stringResource(R.string.alert_title, stringResource(detection.level.label), what)
                val text = resources.lines(detection, state.now).joinToString("\n")
                if (detection.alert != null) {
                    SettingsRow(title, text, onClick = { onOpen(AlertRoute(detection.alertId)) }) { Chevron() }
                } else {
                    SettingsRow(title, text)
                }
            }
        }
    }
}

/** Where something has happened, what, when, and how late the app was. */
private fun Resources.lines(detection: AlertDetection, now: Instant): List<String> {
    val area = shortArea(detection.areaName)
    // The user knows the own places. The area is a help, or all that is left when the place is not known any more.
    val where = names(detection.places).ifEmpty { area }
    val what = getString(R.string.diagnostics_detection_title, where, getString(if (detection.isOver) R.string.diagnostics_action_over else detection.action.label))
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

@get:StringRes
private val AlertAction.label: Int
    get() = when (this) {
        // Never in this list: it is about the notification, and the list is about what the sources say.
        AlertAction.New, AlertAction.Back -> R.string.diagnostics_action_new
        AlertAction.Raised -> R.string.diagnostics_action_raised
        AlertAction.Changed -> R.string.diagnostics_action_changed
        AlertAction.Over -> R.string.diagnostics_action_over
    }
