package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertDetectionRow
import io.github.handsomevictor.weather.data.local.AlertMatchRow
import io.github.handsomevictor.weather.data.remote.vigilance.Bulletin
import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE
import io.github.handsomevictor.weather.data.remote.vigilance.report
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertChange
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertReport
import io.github.handsomevictor.weather.domain.alerts.AlertState
import io.github.handsomevictor.weather.domain.alerts.AlertUpdate
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.SAME_BULLETIN
import io.github.handsomevictor.weather.domain.alerts.updateAlerts
import java.time.Duration
import java.time.Instant

/** What the sources have said. Empty when nobody was asked. */
internal class AlertAnswers(
    /** The newest one that the app has, also when nobody has answered. */
    val bulletin: Bulletin? = null,
    /** From the public alert server, by the position of the place. A position is missing when there was no answer about it. */
    val collected: Map<String, List<Alert>> = emptyMap(),
    /** Positions in [collected] about which the server has more to say than the app could load. What is missing there is not over. */
    val incomplete: Set<String> = emptySet(),
    /** What the issuers have taken back, and when. */
    val cancelled: Map<AlertKey, Instant> = emptyMap(),
    val providerInFrance: AlertProvider? = null,
    val providerElsewhere: AlertProvider? = null,
    val failures: Map<AlertProvider, AlertFailure> = emptyMap(),
    /** Why there is no answer about at least one place, or not a whole one. */
    val failure: AlertFailure? = null,
    /** The newest time that a source gives. */
    val sourceTime: Instant? = null,
)

/** One of the places of the user. */
internal data class WatchedPlace(
    val place: Place,
    /** See [FrenchZones.at]. */
    val zones: List<String>,
    /** The user wants notifications for it. */
    val isOn: Boolean,
    /** The app has looked for alerts here before. */
    val isKnown: Boolean,
) {
    val position: String get() = place.point.id
}

/**
 * Compares what the sources have said with what the app knows, for all places together. It asks and saves nothing. The rules for one
 * alert are in [updateAlerts].
 *
 * @param known the alerts, before.
 * @param matchesBefore which alert concerns which position, before.
 */
internal class AlertComparison(
    private val known: List<TrackedAlert>,
    private val matchesBefore: Set<AlertMatchRow>,
    private val places: List<WatchedPlace>,
    private val minimumLevel: AlertLevel,
    private val answers: AlertAnswers,
    private val names: FrenchZones,
    private val now: Instant,
) {
    private val before = known.associateBy { it.state.alert.key }
    private val positionsBefore = matchesBefore.groupBy({ it.alertId }, { it.gridId })

    /** Without the answers about places that the user has deleted in the meantime. */
    private val collected = answers.collected.filterKeys { position -> places.any { it.position == position } }
    private val inForce = known.map { it.state }.filter { it.endedAt == null }.map { it.alert }

    /**
     * Alerts of the server that it does not mention any more at any of their places that it was asked about. An alert that came
     * directly is not over because of that.
     */
    private val silent: Set<AlertKey> = inForce.filter { it.isBestEffort }.map { it.key }.filter { key ->
        val asked = places.filter { it.wasMatchedBy(key) && it.position in collected }
        asked.isNotEmpty() && asked.none { it.position in answers.incomplete || it.isMentionedWith(key) }
    }.toSet()

    private val update: AlertUpdate = reports().fold(AlertUpdate(known.map { it.state }, emptyList())) { last, report ->
        val next = updateAlerts(last.states, report, now, ::minimumFor)
        AlertUpdate(next.states, last.changes + next.changes)
    }

    /** Something is new, has changed or is over. */
    val hasChanges: Boolean = update.changes.any { !it.alert.isTest }

    private val risen: Set<AlertKey> = update.changes.filter { it.action.sounds }.map { it.alert.key }.toSet()

    /** To be saved, with what still has to be done to their notifications. */
    val alerts: List<TrackedAlert> = update.states
        .map { state ->
            val named = TrackedAlert.textOf(placesToName(state.alert.key))
            before[state.alert.key]?.next(state, named, now, hasRisen = state.alert.key in risen)
                ?: TrackedAlert(state, named, revision = now.epochSecond)
        }
        .filterNot { it.action == null && (it.isLongOver() || it.belongsToNobody()) }

    /** To be saved. */
    val matches: Set<AlertMatchRow> = alerts.flatMap { matchesOf(it.state) }.toSet()

    /** An alert that is over keeps its places, because its page still names them. */
    private fun matchesOf(state: AlertState): List<AlertMatchRow> {
        val key = state.alert.key
        if (state.alert.isTest) return emptyList()
        val around = places.filter { it.isConcernedBy(key) || (state.endedAt != null && it.wasMatchedBy(key)) }
        val seen = AlertMatchRow(AlertMatchRow.CURRENT_LOCATION, key.id)
        val isSeen = around.any { it.place.isCurrentLocation } || (seen in matchesBefore && places.any { it.place.isCurrentLocation })
        return around.map { AlertMatchRow(it.position, key.id) } + listOfNotNull(seen.takeIf { isSeen })
    }

    private fun TrackedAlert.isLongOver() = state.endedAt?.let { it < now - KEPT_AFTER_END } == true

    /** Its area does not belong to its place any more. */
    private fun TrackedAlert.belongsToNobody() = !state.alert.isTest && matchesOf(state).isEmpty()

    /** Only what a source has published, one for each alert. That its time has passed is no news. */
    val detections: List<AlertDetectionRow> = update.changes.groupBy { it.alert.key }.values
        .map { AlertChange(it.first().action, it.last().alert) }
        .filter { (action, alert) ->
            val isGuess = action == AlertAction.Over && alert.key in silent && alert.key !in answers.cancelled
            val last = before[alert.key]?.state?.alert
            !isGuess && (last == null || alert.sourceTime > last.sourceTime)
        }
        .map { (action, alert) ->
            val isWatched = places.any { it.isKnown && (it.isConcernedBy(alert.key) || it.wasMatchedBy(alert.key)) }
            AlertDetectionRow(
                checkId = 0,
                alertId = alert.id,
                action = action.name,
                level = alert.level.name,
                phenomenon = alert.key.phenomenon.name,
                areaName = alert.areaName,
                sourceUpdatedAt = alert.sourceTime.epochSecond,
                detectedAt = now.epochSecond,
                notifiedAt = null,
                isOwed = alerts.any { it.state.alert.key == alert.key && it.action != null },
                delay = if (isWatched) Duration.between(alert.sourceTime, now).seconds.coerceAtLeast(0) else null,
            )
        }

    /** The bulletin comes first. The server is only asked about France when there is no up-to-date bulletin, so it has the last word. */
    private fun reports(): List<AlertReport> {
        val direct = answers.bulletin?.report(places.flatMap { it.zones }, inForce, names)
        val other = collected.takeIf { it.isNotEmpty() }
            ?.let { AlertReport(it.values.flatten().filterNot(::isInBulletin), silent.associateWith { now } + answers.cancelled) }
        return listOfNotNull(direct, other).ifEmpty { listOf(AlertReport()) }
    }

    /**
     * The app has the bulletin from which the server has this alert, or a newer one. The server only knows whole days. So it would
     * bring back an alert that was over at noon.
     */
    private fun isInBulletin(alert: Alert): Boolean {
        val bulletin = answers.bulletin?.takeIf { alert.key.issuer == METEO_FRANCE && alert.key.area in it.zones } ?: return false
        return alert.sourceTime <= bulletin.updatedAt + SAME_BULLETIN
    }

    /** With [AlertLevel.Yellow], every test is heard. */
    private fun minimumFor(key: AlertKey): AlertLevel? = when {
        placesToName(key).isEmpty() -> null
        key.issuer == Alert.TEST_ISSUER -> AlertLevel.Yellow
        else -> minimumLevel
    }

    /** In the order of the app. */
    private fun placesToName(key: AlertKey): List<Place> = when (key.issuer) {
        Alert.TEST_ISSUER -> places.take(1)
        else -> places.filter { it.isOn && it.isConcernedBy(key) }
    }.map { it.place }

    private fun WatchedPlace.isConcernedBy(key: AlertKey): Boolean = when {
        zones.isNotEmpty() -> key.issuer == METEO_FRANCE && key.area in zones
        position in collected && position !in answers.incomplete -> isMentionedWith(key)
        else -> isMentionedWith(key) || wasMatchedBy(key)
    }

    private fun WatchedPlace.isMentionedWith(key: AlertKey): Boolean = collected[position].orEmpty().any { it.key == key }

    private fun WatchedPlace.wasMatchedBy(key: AlertKey): Boolean = position in positionsBefore[key.id].orEmpty()

    private companion object {
        /** So long the page of an alert can still be opened after its end. */
        val KEPT_AFTER_END: Duration = Duration.ofDays(7)
    }
}
