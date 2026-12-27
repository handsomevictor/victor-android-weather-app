package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertReport
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.updateAlerts
import java.time.Instant
import java.time.temporal.ChronoUnit

internal val TEST_ALERT = AlertKey(Alert.TEST_ISSUER, "first place", Phenomenon.Wind)

/**
 * The next state of the test alert, by the same rules as for a real one. See [AlertRepository.setTestAlert].
 *
 * @param known the last test, or null.
 * @return null when there is nothing to end.
 */
internal fun nextTest(
    known: TrackedAlert?,
    level: AlertLevel?,
    end: Instant,
    startAgain: Boolean,
    place: Place,
    now: Instant,
): TrackedAlert? {
    val alert = level?.let {
        Alert(TEST_ALERT, it, areaName = "", start = now, end = end.truncatedTo(ChronoUnit.SECONDS), sourceTime = now, issuerName = "")
    }
    val report = if (alert == null) AlertReport(ended = mapOf(TEST_ALERT to now)) else AlertReport(listOf(alert))
    val isNew = known == null || (startAgain && alert != null)
    val before = if (isNew) emptyList() else listOf(known.state)
    val update = updateAlerts(before, report, now) { AlertLevel.Yellow }
    val state = update.states.singleOrNull() ?: return null
    val named = TrackedAlert.textOf(listOf(place))
    if (known == null) return TrackedAlert(state, named, revision = now.epochSecond)
    if (!isNew) return known.next(state, named, now, hasRisen = update.changes.any { it.action.sounds })
    // The notification of the last test can still be there.
    val restarted = state.copy(shownLevel = known.state.shownLevel)
    val revision = maxOf(known.revision + 1, now.epochSecond)
    return TrackedAlert(restarted, named, known.shownPlaces, revision, isUnconfirmed = known.isUnconfirmed)
}
