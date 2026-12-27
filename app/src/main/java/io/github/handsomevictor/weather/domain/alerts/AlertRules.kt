package io.github.handsomevictor.weather.domain.alerts

import java.time.Duration
import java.time.Instant

/** What has to happen to the notification of an alert. */
enum class AlertAction(
    /** The phone makes a sound or vibrates. */
    val sounds: Boolean,
) {
    New(sounds = true),

    /** The same notification with a higher level. */
    Raised(sounds = true),

    /** Lowered, or at other times. The notification changes silently. */
    Changed(sounds = false),

    /** The user wants to see it again, and has already heard it. The notification comes back silently. */
    Back(sounds = false),

    /** The notification has to go away. */
    Over(sounds = false),
}

/** What the app remembers about one alert, so that it never tells the same thing twice and never forgets to tell it. */
data class AlertState(
    /** What is known now. */
    val alert: Alert,
    /** What the notification said last, with a sound or silently. Null: the user was told nothing yet. */
    val told: Alert? = null,
    /** Null while there is no notification. Otherwise the highest level that it has had. */
    val shownLevel: AlertLevel? = null,
    /** The user wants a notification of it. */
    val isWanted: Boolean = false,
    /** Null while it is in force or still ahead. */
    val endedAt: Instant? = null,
    /**
     * Only a level above this one sounds. It is the one that has sounded last, and it falls together with the alert, whether a
     * notification says so or not, see [fallen]. So an alert that was lowered is heard when it rises, whenever the app has looked.
     * One that comes back into sight is not. Null: the user was told nothing yet.
     */
    val knownLevel: AlertLevel? = told?.level,
    /** It is below the minimum of the user, and only its notification is still there. That one changes without a sound. */
    val isQuiet: Boolean = false,
) {
    /**
     * What still has to be done to the notification. It follows only from what is saved here. So it is still there after the app
     * was killed, and nothing is repeated as long as nothing changes.
     */
    val action: AlertAction?
        get() = when {
            !isWanted -> AlertAction.Over.takeIf { shownLevel != null }
            told == null || knownLevel == null -> AlertAction.New
            alert.level > knownLevel && !isQuiet -> AlertAction.Raised
            shownLevel == null -> AlertAction.Back
            else -> AlertAction.Changed.takeIf { alert.comparedTo(told) != null }
        }

    /** [action] was done, and the notification says [shown] now. */
    fun done(action: AlertAction, shown: Alert): AlertState {
        if (action == AlertAction.Over) return copy(shownLevel = null)
        val highest = if (action == AlertAction.New) shown.level else maxOf(shownLevel ?: shown.level, shown.level)
        val heard = shown.level.takeIf { action.sounds } ?: knownLevel ?: shown.level
        // The alert can have fallen while the notification was on its way.
        return copy(told = shown, shownLevel = highest, knownLevel = minOf(heard, alert.level))
    }
}

/**
 * The answer of a source. What it does not mention stays as it is: a missing alert is not the end of it, and an empty answer
 * changes nothing.
 */
data class AlertReport(
    val alerts: List<Alert> = emptyList(),
    /** What the source says is not in force, and when it has said so. */
    val ended: Map<AlertKey, Instant> = emptyMap(),
)

/** What has happened to one alert, whether the user wants to know it or not. */
data class AlertChange(val action: AlertAction, val alert: Alert)

data class AlertUpdate(
    /** To be saved. What has to happen to the notifications is in [AlertState.action]. */
    val states: List<AlertState>,
    val changes: List<AlertChange>,
)

/** The same bulletin arrives by two ways at slightly different times, and it can be out some minutes before it starts. */
internal val SAME_BULLETIN: Duration = Duration.ofMinutes(10)

/**
 * The rules of docs/06-notifications.md, without any side effect: old state and new data in, new state and actions out.
 *
 * @param report empty when the source could not be asked. Then only time has passed.
 * @param minimumFor from which level on the user wants notifications of this alert. Null: none, because its places are switched off.
 */
fun updateAlerts(states: List<AlertState>, report: AlertReport, now: Instant, minimumFor: (AlertKey) -> AlertLevel?): AlertUpdate {
    val known = states.associateBy { it.alert.key }
    val reported = report.alerts.groupBy { it.key }.mapValues { (_, parts) -> parts.asOne() }
    val changes = mutableListOf<AlertChange>()
    val updated = (known.keys + reported.keys).mapNotNull { key ->
        val before = known[key]
        val news = reported[key]?.takeUnless { before != null && it.isOutdatedBy(before.alert) }
        val clearedAt = report.ended[key]?.takeUnless { reported[key] != null || before == null || before.alert.isNewerThan(it) }
        val minimum = minimumFor(key)
        // Until the source has said this, only the time has passed. The app often hears of it later, when more parts of the known alert
        // are over. What the user has to hear must not depend on that.
        val saidAt = minOf(now, news?.sourceTime ?: clearedAt ?: now)
        val old = before?.at(saidAt)?.fallen(minimum)
        val new = learn(old, news, clearedAt, now)?.at(now)?.fallen(minimum) ?: return@mapNotNull null
        whatHappened(before, old, new)?.let { changes += AlertChange(it, new.alert) }
        new.wantedFrom(minimum, now)
    }
    return AlertUpdate(updated, changes)
}

/** Adds what the source says to what was known. Null when there is nothing to remember. */
private fun learn(old: AlertState?, news: Alert?, clearedAt: Instant?, now: Instant): AlertState? = when {
    old == null -> news?.leftAt(now)?.let { AlertState(it) }

    // It was over and comes back after a gap: another alert. The notification of the first one can still be there.
    news != null && old.endedAt != null && news.start > old.endedAt ->
        news.leftAt(now)?.let { AlertState(it, shownLevel = old.shownLevel) } ?: old

    news != null -> old.with(old.alert.continuedBy(news), now)

    clearedAt != null -> old.copy(
        alert = old.alert.copy(sourceTime = maxOf(clearedAt, old.alert.sourceTime)),
        endedAt = minOf(clearedAt, old.endedAt ?: now),
    )

    else -> old
}

/** Only the time passes. */
private fun AlertState.at(time: Instant): AlertState = if (endedAt == null) with(alert, time) else this

/** After a fall the next rise is news again. While the places are switched off, nothing is told and nothing is forgotten. */
private fun AlertState.fallen(minimum: AlertLevel?): AlertState =
    if (knownLevel == null || minimum == null) this else copy(knownLevel = minOf(knownLevel, lastLevel))

/** The level now, or the one at its end. */
private val AlertState.lastLevel: AlertLevel get() = if (endedAt == alert.end) alert.periods.last().level else alert.level

/** Over by its own end, or what is left of it. */
private fun AlertState.with(alert: Alert, now: Instant): AlertState {
    val left = alert.leftAt(now)
    return if (left != null) copy(alert = left, endedAt = null) else copy(alert = alert, endedAt = alert.end)
}

/** The direct way has the exact times. So it is better for the same bulletin, and the other way only counts with the next one. */
private fun Alert.isOutdatedBy(known: Alert): Boolean = when {
    isBestEffort == known.isBestEffort -> sourceTime < known.sourceTime
    isBestEffort -> sourceTime <= known.sourceTime + SAME_BULLETIN
    else -> sourceTime < known.sourceTime - SAME_BULLETIN
}

private fun Alert.isNewerThan(clearedAt: Instant) = clearedAt < if (isBestEffort) sourceTime - SAME_BULLETIN else sourceTime

/** A bulletin only speaks about the time after it, and starts every alert anew. How it really began is known from those before. */
private fun Alert.continuedBy(news: Alert): Alert {
    val isInForce = start <= news.sourceTime && news.start <= news.sourceTime + SAME_BULLETIN
    val before = if (isInForce) periods.leadingTo(news.start) else emptyList()
    val isSameBulletin = news.sourceTime <= sourceTime + SAME_BULLETIN
    val texts = if (isSameBulletin) news.texts.ifEmpty { texts } else news.texts
    return news.copy(texts = texts).withPeriods(before + news.periods) ?: this
}

/** Today and tomorrow can come as two messages. The text of the more serious one counts, then that of the earlier one. */
private fun List<Alert>.asOne(): Alert? {
    val order = compareByDescending<Alert> { it.level }
        .thenBy { it.start }
        .thenByDescending { it.sourceTime }
        .thenBy { it.texts.toString() }
    return minWith(order).withPeriods(flatMap { it.periods })
        ?.copy(sourceTime = maxOf { it.sourceTime }, isEndKnown = all { it.isEndKnown })
}

/**
 * A notification stays when the source lowers its alert below the minimum: the user should see that it got better. It goes away when
 * the user raises the minimum above it.
 */
private fun AlertState.wantedFrom(minimum: AlertLevel?, now: Instant): AlertState {
    // After the end that the notification says, Android can have removed it, see AlertNotifier. When the alert goes on, it has to come
    // back. A change would do nothing without a notification.
    val isLost = endedAt == null && told != null && told.end <= now
    val highest = if (told != null && shownLevel != null && !isLost) maxOf(alert.level, shownLevel) else alert.level
    val isWanted = endedAt == null && minimum != null && highest >= minimum
    val isQuiet = isWanted && alert.level < minimum
    return copy(isWanted = isWanted, shownLevel = shownLevel.takeUnless { isLost && isWanted }, isQuiet = isQuiet)
}

/**
 * @param before as the app has known it.
 * @param old the same when the source has said something new about it.
 */
private fun whatHappened(before: AlertState?, old: AlertState?, new: AlertState): AlertAction? = when {
    before == null || old == null -> AlertAction.New
    new.endedAt != null -> AlertAction.Over.takeIf { before.endedAt == null }
    old.endedAt != null && new.alert.start > old.endedAt -> AlertAction.New
    new.alert.level > old.lastLevel -> AlertAction.Raised
    else -> new.alert.comparedTo(before.alert)
}

/** The difference for somebody who knows [before]. Null when it says the same. */
private fun Alert.comparedTo(before: Alert?): AlertAction? = when {
    before == null -> AlertAction.New
    level > before.level -> AlertAction.Raised
    level != before.level || periods != before.periods || isEndKnown != before.isEndKnown -> AlertAction.Changed
    hasOtherHeadline(before) -> AlertAction.Changed
    else -> null
}

/** Another headline, but not only because it came by another way. The longer texts are not part of a notification. */
private fun Alert.hasOtherHeadline(before: Alert) =
    isBestEffort == before.isBestEffort && texts.map { it.headline } != before.texts.map { it.headline }
