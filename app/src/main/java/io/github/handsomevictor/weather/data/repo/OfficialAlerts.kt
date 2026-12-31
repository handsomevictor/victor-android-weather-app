package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.local.AlertDao
import io.github.handsomevictor.weather.data.local.AlertLogRow
import io.github.handsomevictor.weather.data.local.isAlertFor
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.leftAt
import io.github.handsomevictor.weather.domain.alerts.partsAtItsLevel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The alerts, from the sources to the notifications that are owed.
 *
 * A check has two steps. First it asks the sources, which can take a minute. Then [learn] compares their answers with what is known at
 * that moment, and saves the result. Only the second step keeps other callers waiting.
 */
class OfficialAlerts(
    private val dao: AlertDao,
    private val places: Flow<List<Place>>,
    private val settings: AlertSettings,
    private val bulletins: FrenchBulletins,
    private val collected: CollectedAlerts,
    private val frenchZones: FrenchZones,
    private val json: Json,
    private val clock: Clock,
    private val background: CoroutineDispatcher,
) : AlertRepository {
    private val zones = PlaceZones(dao, frenchZones)
    private val asking = Mutex()
    private val saving = Mutex()

    override fun active(place: Place): Flow<List<Alert>> = combine(dao.observeAt(place.point.id), clock.minutes()) { rows, now ->
        val own = if (rows.isEmpty()) emptyList() else zones.of(place)
        rows.mapNotNull { it.toTracked(json)?.state }
            .filter { it.endedAt == null && !it.alert.isTest && isAlertFor(own, it.alert.id) }
            .mapNotNull { it.alert.leftAt(now) }
            .sortedWith(compareByDescending<Alert> { it.level }.thenBy { it.start }.thenBy { it.id })
    }.distinctUntilChanged().flowOn(background)

    override fun alert(id: String): Flow<AlertDetails?> =
        combine(dao.observe(id), dao.observePositionsOf(id), places, clock.minutes()) { row, positions, all, now ->
            val state = row?.toTracked(json)?.state ?: return@combine null
            AlertDetails(
                alert = state.alert.takeIf { state.endedAt == null }?.leftAt(now) ?: state.alert,
                places = if (state.alert.isTest) all.take(1) else all.filter { it.point.id in positions && isAlertFor(zones.of(it), id) },
                endedAt = state.endedAt ?: state.alert.end.takeIf { it <= now },
            )
        }.distinctUntilChanged().flowOn(background)

    override fun coverage(place: Place): Flow<AlertCoverage?> = collected.countries.map { countries ->
        val country = place.countryCode?.uppercase()
        when {
            zones.of(place).isNotEmpty() -> AlertCoverage.Official
            // Overseas. What the server has for France is only about the metropolitan part.
            country == "FR" -> AlertCoverage.None
            else -> countries[country]?.let { if (it) AlertCoverage.BestEffort else AlertCoverage.None }
        }
    }.distinctUntilChanged().flowOn(background)

    override val isNeeded: Flow<Boolean> =
        combine(places, settings.choices) { all, choices -> all.any(choices::isOnFor) }.distinctUntilChanged()

    override suspend fun check(reason: CheckReason, onSaved: suspend () -> Unit): CheckOutcome = withContext(background) {
        asking.withLock {
            val choices = settings.choices.first()
            dao.deleteUnused()
            val looked = places.first().filter { !reason.isInBackground || choices.isOnFor(it) }
            if (looked.isEmpty()) {
                learn(AlertAnswers())
                CheckOutcome.NothingToCheck
            } else {
                ask(looked, reason, onSaved)
            }
        }
    }

    private suspend fun ask(looked: List<Place>, reason: CheckReason, onSaved: suspend () -> Unit): CheckOutcome {
        val zonesOf = looked.associateWith { zones.of(it) }
        val (french, others) = looked.partition { zonesOf.getValue(it).isNotEmpty() }
        val direct = if (french.isEmpty()) null else bulletins.ask(french.flatMap(zonesOf::getValue).toSet())

        val forServer = if (direct != null && direct.provider == null) looked else others
        if (forServer.isEmpty()) return learn(answersFrom(french, others, direct), reason).outcome
        // The server can take minutes. An alert that is already known does not wait for it, and stays known when Android ends the app.
        val first = if (direct?.provider == null) null else learn(answersFrom(french, others, direct), reason).also { onSaved() }
        val server = collected.ask(forServer.associateWith(zonesOf::getValue))
        val whole = learn(answersFrom(french, others, direct, server), reason, first)
        if (others.isNotEmpty()) {
            onSaved()
            collected.updateCountries(others)
        }
        return whole.outcome
    }

    private fun answersFrom(
        french: List<Place>, others: List<Place>, direct: FrenchBulletins.Answer?, server: CollectedAlerts.Answer? = null,
    ): AlertAnswers {
        val answered = server?.alerts.orEmpty()
        fun serverIfItKnows(places: List<Place>) =
            AlertProvider.PublicAlertServer.takeIf { places.isNotEmpty() && places.all { it.point.id in answered } }
        val providerInFrance = direct?.provider ?: serverIfItKnows(french)
        return AlertAnswers(
            bulletin = direct?.bulletin,
            collected = answered,
            incomplete = server?.incomplete.orEmpty(),
            cancelled = server?.cancelled.orEmpty(),
            providerInFrance = providerInFrance,
            providerElsewhere = serverIfItKnows(others),
            failures = direct?.failures.orEmpty() + listOfNotNull(server?.failure?.let { AlertProvider.PublicAlertServer to it }),
            // Of several reasons the first one counts: it is about the source that should have answered.
            failure = if (direct != null && providerInFrance == null) direct.failures.values.first() else server?.failure,
            sourceTime = listOfNotNull(direct?.bulletin?.updatedAt?.takeIf { direct.provider != null }, server?.sourceTime).maxOrNull(),
        )
    }

    /** @property line of the check in the log. */
    private class Learned(val outcome: CheckOutcome, val line: Long)

    /**
     * Compares the answers with what is known, and saves the result together with the notifications that are owed now.
     *
     * @param reason of the check, for the log. Null when nobody was asked: time has passed, or the user has changed something.
     * @param first what was learned from the first answers of the same check.
     */
    private suspend fun learn(answers: AlertAnswers, reason: CheckReason? = null, first: Learned? = null): Learned = saving.withLock {
        var learned: Learned?
        do learned = tryToLearn(answers, reason, first) while (learned == null)
        dao.deleteLogBefore((now() - ALERTS_KEPT_FOR).epochSecond)
        learned
    }

    /** Null when the user has deleted a place in this moment, or has taken that back. */
    private suspend fun tryToLearn(answers: AlertAnswers, reason: CheckReason?, first: Learned?): Learned? {
        val now = now()
        // The first thing that is read, so that everything else is at least as new.
        val positions = dao.positions()
        val choices = settings.choices.first()
        val watched = places.first().map { place ->
            val saved = zones.saved(place)
            WatchedPlace(place, saved ?: zones.of(place), isOn = choices.isOnFor(place), isKnown = saved != null)
        }
        val rows = dao.alerts()
        val matches = dao.matches().toSet()
        val known = rows.mapNotNull { it.toTracked(json) }
        val comparison = AlertComparison(known, matches, watched, choices.minimumLevel, answers, frenchZones, now)
        val outcome = when {
            answers.failure != null -> CheckOutcome.Failed(answers.failure)
            comparison.hasChanges || first?.outcome == CheckOutcome.Updated -> CheckOutcome.Updated
            else -> CheckOutcome.Unchanged
        }
        // Every page with alerts reads these tables again after a change. So nothing is written that stays the same.
        val line = dao.save(
            before = positions,
            alerts = comparison.alerts.map { it.toRow(json) }.takeIf { it.toSet() != rows.toSet() },
            matches = comparison.matches.takeIf { it != matches }?.toList(),
            zones = watched.filter { !it.isKnown && answers.isAbout(it) }.associate { it.place.id to zones.textOf(it.place, it.zones) },
            check = reason?.let { logRow(first?.line ?: 0, it, outcome, answers, now, comparison.detections.isNotEmpty()) },
            detections = comparison.detections,
        )
        return line?.let { Learned(outcome, it) }
    }

    override suspend fun expire() {
        withContext(background) { learn(AlertAnswers()) }
    }

    override suspend fun nextEnd(): Instant? = withContext(background) {
        val now = now()
        known().map { it.state }.filter { it.endedAt == null && (it.isWanted || it.shownLevel != null) }
            .minOfOrNull { it.alert.partsAtItsLevel(now).first().end }
    }

    override suspend fun hasSerious(): Boolean = withContext(background) {
        val now = now()
        known().filter { it.state.endedAt == null && !it.state.alert.isTest && it.places.isNotEmpty() }
            .mapNotNull { it.state.alert.leftAt(now) }
            .any { it.level >= AlertLevel.Orange }
    }

    override suspend fun pending(): List<PendingNotification> = withContext(background) {
        saving.withLock {
            val all = places.first()
            known().mapNotNull { known ->
                known.pending(all)?.also { if (known.handedOut() != known) dao.update(known.handedOut().toRow(json)) }
            }
        }.sortedWith(
            compareBy<PendingNotification> { it.action != AlertAction.Over }.thenByDescending { it.alert.level }.thenBy { it.alert.id },
        )
    }

    override suspend fun confirm(notification: PendingNotification, isShown: Boolean) = withContext(background) {
        saving.withLock {
            val known = dao.alert(notification.alert.id)?.toTracked(json) ?: return@withLock
            val minimum = settings.choices.first().minimumLevel
            val told = if (isShown) dao.detectionsOf(notification.alert.id).toldBy(notification, minimum) else emptyList()
            dao.confirm(known.confirmed(notification).toRow(json), told, now().epochSecond)
        }
    }

    override val diagnostics: Flow<AlertDiagnostics> = combine(
        dao.observeLog(ENOUGH_FOR_A_DAY),
        detections(AlertDiagnostics.DETECTIONS),
        dao.observeLastCheckWith(SUCCESSFUL),
        isNeeded,
        clock.minutes(),
        ::diagnosticsOf,
    ).distinctUntilChanged().flowOn(background)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun detections(count: Int): Flow<List<AlertDetection>> =
        dao.observeDetections(ENOUGH_CHANGES).map { it.byAlert().take(count) }.distinctUntilChanged().flatMapLatest { logged ->
            combine(dao.observeWith(logged.map { it.id }), dao.observeMatches(), places) { alerts, matches, all ->
                detectionsOf(logged, alerts.mapNotNull { it.toTracked(json)?.state?.alert }, matches, all.associateWith { zones.of(it) })
            }
        }

    override suspend fun setTestAlert(level: AlertLevel?, end: Instant, startAgain: Boolean) = withContext(background) {
        saving.withLock {
            val place = places.first().firstOrNull() ?: return@withLock
            val known = dao.alert(TEST_ALERT.id)?.toTracked(json)
            val next = nextTest(known, level, end, startAgain, place, now()) ?: return@withLock
            dao.put(next.toRow(json))
        }
    }

    /** Whole seconds, because more is not saved. */
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.SECONDS)

    private suspend fun known(): List<TrackedAlert> = dao.alerts().mapNotNull { it.toTracked(json) }

    private companion object {
        /** Lines of the log. With a check every quarter of an hour there are about 100 a day, and some more for the widgets. */
        const val ENOUGH_FOR_A_DAY = 400

        /** Lines about alerts. The last ten alerts are among them, also when each of them has changed many times. */
        const val ENOUGH_CHANGES = 300
    }
}

private fun logRow(
    line: Long, reason: CheckReason, outcome: CheckOutcome, answers: AlertAnswers, now: Instant, isNews: Boolean,
) = AlertLogRow(
    id = line,
    checkedAt = now.epochSecond,
    sourceUpdatedAt = answers.sourceTime?.epochSecond,
    detectedAt = now.epochSecond.takeIf { isNews },
    notifiedAt = null,
    result = outcome.result,
    reason = reason.name,
    providerInFrance = answers.providerInFrance?.name,
    providerElsewhere = answers.providerElsewhere?.name,
    failures = failuresText(answers.failures),
)

/** There was an answer about this place, or there is at least a saved one. */
private fun AlertAnswers.isAbout(place: WatchedPlace) = place.position in collected || (bulletin != null && place.zones.isNotEmpty())
