package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertDetectionRow
import io.github.handsomevictor.weather.data.local.AlertLogRow
import io.github.handsomevictor.weather.data.local.AlertMatchRow
import io.github.handsomevictor.weather.data.local.isAlertFor
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import java.time.Duration
import java.time.Instant
import kotlin.enums.enumEntries

/** The phone has started it by itself. */
internal val CheckReason.isInBackground: Boolean
    get() = this == CheckReason.Periodic || this == CheckReason.FixedTime || this == CheckReason.WidgetRefresh

/** So long after its end an alert is in the list of the past ones, and its page can be opened. The checks are kept as long. */
internal val ALERTS_KEPT_FOR: Duration = Duration.ofDays(90)

/** With less time between them, two checks are one: nobody publishes something new so fast. */
internal val SAME_CHECK: Duration = Duration.ofMinutes(1)

/** What the page of the diagnostics shows. */
internal fun diagnosticsOf(
    /** The newest first. */
    checks: List<AlertLogRow>,
    detections: List<AlertDetection>,
    lastSuccess: Long?,
    isNeeded: Boolean,
    now: Instant,
): AlertDiagnostics {
    val records = checks.mapNotNull { it.toRecord() }
    val intervals = records.zipWithNext { check, before -> check to Duration.between(before.time, check.time) }
        // Below zero the clock of the phone was set back.
        .filter { (check, interval) -> check.time > now - AlertDiagnostics.INTERVALS_OF && !interval.isNegative }
    // The next check is at least that late.
    val open = records.firstOrNull()?.takeIf { isNeeded }?.let { Duration.between(it.time, now) }?.takeUnless { it.isNegative }
    return AlertDiagnostics(
        lastSuccess = lastSuccess?.let(Instant::ofEpochSecond),
        // Whoever opens the app often would only see that.
        checks = records.filter { it.reason.isInBackground }.take(AlertDiagnostics.CHECKS),
        detections = detections,
        medianInterval = intervals.filter { (check, interval) -> check.reason.isInBackground && interval >= SAME_CHECK }
            .map { it.second }.median(),
        longestInterval = (intervals.map { it.second } + listOfNotNull(open)).maxOrNull(),
        providerInFrance = checks.firstNotNullOfOrNull { named<AlertProvider>(it.providerInFrance) },
        providerElsewhere = checks.firstNotNullOfOrNull { named<AlertProvider>(it.providerElsewhere) },
    )
}

/**
 * What the log says about one alert, from its beginning to its end.
 *
 * @param rows the newest first.
 * @param isReplaced later there was another alert of the same kind in the same area. Only that one still has a page.
 */
internal data class LoggedAlert(val rows: List<AlertDetectionRow>, val isReplaced: Boolean) {
    val id: String get() = rows.first().alertId
    val isOver: Boolean get() = rows.first().action == AlertAction.Over.name

    /** What it was at last. An end says nothing about that. */
    val last: AlertDetectionRow get() = rows.firstOrNull { it.action != AlertAction.Over.name } ?: rows.first()

    /** The last time that the user had to hear of it. */
    val news: AlertDetectionRow get() = rows.firstOrNull { it.action == AlertAction.New.name || it.action == AlertAction.Raised.name } ?: last
}

/** The one with the newest news first. The receiver has the newest line first, too. */
internal fun List<AlertDetectionRow>.byAlert(): List<LoggedAlert> {
    val all = mutableListOf<MutableList<AlertDetectionRow>>()
    val open = mutableMapOf<String, MutableList<AlertDetectionRow>>()
    for (row in this) {
        open.getOrPut(row.alertId) { mutableListOf<AlertDetectionRow>().also(all::add) } += row
        // What is older than its beginning belongs to an earlier alert.
        if (row.action == AlertAction.New.name) open -= row.alertId
    }
    val seen = mutableSetOf<String>()
    return all.map { rows -> LoggedAlert(rows, isReplaced = !seen.add(rows.first().alertId)) }
}

/**
 * The names of the places are looked up and not saved, because the log is still there when a place is deleted.
 *
 * @param alerts those that are still known, and [matches] where they are.
 * @param places with their French zones.
 */
internal fun detectionsOf(
    logged: List<LoggedAlert>, alerts: List<Alert>, matches: List<AlertMatchRow>, places: Map<Place, List<String>>,
): List<AlertDetection> {
    val known = alerts.associateBy { it.id }
    val positions = matches.groupBy({ it.alertId }, { it.gridId })
    return logged.mapNotNull { one ->
        val own = AlertKey.placeIn(one.id)
        val here = positions[one.id].orEmpty()
        val named = places.filter { (place, zones) ->
            // The phone can have been somewhere else at that time.
            (place.point.id in here && isAlertFor(zones, one.id)) || (place.id == own && !place.isCurrentLocation)
        }
        one.toDetection(known[one.id].takeUnless { one.isReplaced }, named.keys.toList())
    }
}

private fun List<Duration>.median(): Duration? {
    if (isEmpty()) return null
    val sorted = sorted()
    return (sorted[(size - 1) / 2] + sorted[size / 2]).dividedBy(2)
}

internal val CheckOutcome.result: String
    get() = when (this) {
        CheckOutcome.Updated -> "Updated"
        is CheckOutcome.Failed -> reason.name
        else -> "Unchanged"
    }

/** Those of [CheckOutcome.result] that mean that a source has answered for every place. */
internal val SUCCESSFUL = listOf(CheckOutcome.Updated, CheckOutcome.Unchanged).map { it.result }

internal fun failuresText(failures: Map<AlertProvider, AlertFailure>): String =
    failures.entries.joinToString(" ") { (provider, failure) -> "$provider=$failure" }

/**
 * What [notification] tells the user for the first time. That can be long after it was found: alerts were switched off, or there was no
 * permission.
 *
 * @receiver what was found about one alert, the newest first.
 * @param minimum the user does not want to know what is below it. Only a notification that is already there says that too.
 */
internal fun List<AlertDetectionRow>.toldBy(notification: PendingNotification, minimum: AlertLevel): List<AlertDetectionRow> =
    // A check can find something while the notification is on its way.
    dropWhile { it.detectedAt > notification.revision }
        // Everything before belongs to an earlier notification, or to an alert that was over before anybody was told.
        .takeWhile { it.notifiedAt == null && it.action != AlertAction.Over.name }
        .filter { row -> row.isOwed || named<AlertLevel>(row.level).let { it != null && it >= minimum } }

/** Null when another version of the app has written something that this one does not know. */
private fun AlertLogRow.toRecord(): CheckRecord? {
    val outcome = when (result) {
        CheckOutcome.Updated.result -> CheckOutcome.Updated
        CheckOutcome.Unchanged.result -> CheckOutcome.Unchanged
        else -> CheckOutcome.Failed(named<AlertFailure>(result) ?: return null)
    }
    return CheckRecord(
        time = Instant.ofEpochSecond(checkedAt),
        reason = named<CheckReason>(reason) ?: return null,
        outcome = outcome,
        providers = listOfNotNull(named<AlertProvider>(providerInFrance), named<AlertProvider>(providerElsewhere)).distinct(),
        failures = failures.split(' ').mapNotNull { text ->
            val provider = named<AlertProvider>(text.substringBefore('='))
            val failure = named<AlertFailure>(text.substringAfter('='))
            if (provider != null && failure != null) provider to failure else null
        }.toMap(),
        sourceTime = sourceUpdatedAt?.let(Instant::ofEpochSecond),
    )
}

private fun LoggedAlert.toDetection(alert: Alert?, places: List<Place>): AlertDetection? = AlertDetection(
    alertId = id,
    action = named<AlertAction>(last.action) ?: return null,
    isOver = isOver,
    level = named<AlertLevel>(last.level) ?: return null,
    phenomenon = named<Phenomenon>(last.phenomenon) ?: return null,
    areaName = last.areaName,
    sourceTime = Instant.ofEpochSecond(news.sourceUpdatedAt),
    detectedAt = Instant.ofEpochSecond(news.detectedAt),
    notifiedAt = news.notifiedAt?.let(Instant::ofEpochSecond),
    delay = news.delay?.let(Duration::ofSeconds),
    alert = alert,
    places = places,
)

private inline fun <reified T : Enum<T>> named(name: String?): T? = enumEntries<T>().firstOrNull { it.name == name }
