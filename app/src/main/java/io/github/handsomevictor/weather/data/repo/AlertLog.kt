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
 * The names of the places are looked up and not saved, because the log is still there when a place is deleted.
 *
 * @param alerts those that are still known, and [matches] where they are.
 * @param places with their French zones.
 */
internal fun detectionsOf(
    rows: List<AlertDetectionRow>, alerts: List<Alert>, matches: List<AlertMatchRow>, places: Map<Place, List<String>>,
): List<AlertDetection> {
    val known = alerts.associateBy { it.id }
    val positions = matches.groupBy({ it.alertId }, { it.gridId })
    return rows.mapNotNull { row ->
        val own = AlertKey.placeIn(row.alertId)
        val here = positions[row.alertId].orEmpty()
        val named = places.filter { (place, zones) ->
            // The phone can have been somewhere else at that time.
            (place.point.id in here && isAlertFor(zones, row.alertId)) || (place.id == own && !place.isCurrentLocation)
        }
        row.toDetection(known[row.alertId], named.keys.toList())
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

private fun AlertDetectionRow.toDetection(alert: Alert?, places: List<Place>): AlertDetection? = AlertDetection(
    alertId = alertId,
    action = named<AlertAction>(action) ?: return null,
    level = named<AlertLevel>(level) ?: return null,
    phenomenon = named<Phenomenon>(phenomenon) ?: return null,
    areaName = areaName,
    sourceTime = Instant.ofEpochSecond(sourceUpdatedAt),
    detectedAt = Instant.ofEpochSecond(detectedAt),
    notifiedAt = notifiedAt?.let(Instant::ofEpochSecond),
    delay = delay?.let(Duration::ofSeconds),
    alert = alert,
    places = places,
)

private inline fun <reified T : Enum<T>> named(name: String?): T? = enumEntries<T>().firstOrNull { it.name == name }
