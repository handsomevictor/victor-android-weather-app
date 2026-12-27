package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertCountryRow
import io.github.handsomevictor.weather.data.local.AlertDao
import io.github.handsomevictor.weather.data.local.AlertMessageRow
import io.github.handsomevictor.weather.data.local.readOrNull
import io.github.handsomevictor.weather.data.remote.cap.CapAlerts
import io.github.handsomevictor.weather.data.remote.cap.CapMessage
import io.github.handsomevictor.weather.data.remote.cap.Cell
import io.github.handsomevictor.weather.data.remote.cap.PublicAlertServer
import io.github.handsomevictor.weather.data.remote.cap.inForce
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The alerts that the public alert server has collected: for places outside of France, and for France when nothing else works. A message
 * never changes. So each one is loaded once, and kept as long as the server lists it.
 */
class CollectedAlerts(
    private val server: PublicAlertServer,
    private val alerts: CapAlerts,
    private val dao: AlertDao,
    private val json: Json,
    private val clock: Clock,
    /** False when Android itself says that there is no network at all. */
    private val hasNetwork: () -> Boolean,
    /** So long one look at the server may take. Android ends a work in the background after 10 minutes, with everything it has found. */
    private val patience: Duration = Duration.ofMinutes(5),
) {
    /**
     * @property alerts by the position of the place. A position is missing when there was no answer about it.
     * @property incomplete positions where a message could not be loaded.
     * @property cancelled what the issuers have taken back, and when.
     * @property failure why something is missing.
     * @property sourceTime when the newest message was sent.
     */
    class Answer(
        val alerts: Map<String, List<Alert>>,
        val incomplete: Set<String>,
        val cancelled: Map<AlertKey, Instant>,
        val failure: AlertFailure?,
        val sourceTime: Instant?,
    )

    /** @param places with their French zones. */
    suspend fun ask(places: Map<Place, List<String>>): Answer {
        val cells = places.entries.groupBy { Cell.of(it.key.point) }
        val look = Look(cells.keys)
        withTimeoutOrNull(patience.toMillis()) { look.start() }

        val found = mutableMapOf<String, List<Alert>>()
        val incomplete = mutableSetOf<String>()
        val cancelled = mutableMapOf<AlertKey, Instant>()
        var failure = cells.keys.firstNotNullOfOrNull { look.problems[it] }?.failure
        var sourceTime: Instant? = null
        val owners = owners()
        for ((cell, around) in cells) {
            val problem = look.problems[cell]
            if (problem?.isListed == false) continue
            val messages = Messages(dao.messagesIn(cell.id))
            sourceTime = listOfNotNull(sourceTime, messages.newest).maxOrNull()
            for ((place, zones) in around.map { (place, zones) -> place.copy(id = owners[place.point.id] ?: place.id) to zones }) {
                val problemHere = failureOf {
                    cancelled += messages.cancelledAt(place, zones)
                    val here = messages.at(place, zones)
                    // Another place at this grid point can lie in another French department. Everywhere else its alerts are the same.
                    found[place.point.id] = if (zones.isEmpty()) here else (found[place.point.id].orEmpty() + here).distinctBy { it.key }
                }
                failure = failure ?: problemHere
                if (problem != null) incomplete += place.point.id
            }
        }
        return Answer(found, incomplete, cancelled, failure, sourceTime)
    }

    /**
     * The phone can be at a saved place. Then an alert without a code for its area could have the id of either one, and it must keep the
     * one with which it began, also when that place is deleted. The result has that id, by the position.
     */
    private suspend fun owners(): Map<String, Long> {
        val positions = dao.positions()
        return dao.matches().mapNotNull { match -> AlertKey.placeIn(match.alertId)?.let { match.gridId to it } }
            .filter { (position, id) -> positions.none { it.id == id && it.gridId != position } }
            .sortedByDescending { (_, id) -> id }.toMap()
    }

    /** @property isListed the server has at least said which messages there are. */
    private class Problem(val failure: AlertFailure, val isListed: Boolean)

    /** One look at the server, for several cells. One that fails never keeps the others from being asked. */
    private inner class Look(private val cells: Set<Cell>) {
        /** What is missing about which cell. In the beginning that is everything. */
        val problems = cells.associateWithTo(mutableMapOf()) { Problem(noAnswer(), isListed = false) }
        private var hasFailed = false

        /** Only Android knows whether there is no network, or no way to this one address. */
        private val isOver get() = hasFailed && !hasNetwork()

        /** When the time is over before the server has said anything. */
        private fun noAnswer() = if (hasNetwork()) AlertFailure.Unreachable else AlertFailure.NoConnection

        /** In another order each time. So when it takes too long, it is not always the same ones for which no time is left. */
        suspend fun start() {
            for (cell in cells.shuffled()) if (!isOver) update(cell)
        }

        /** After a broken connection the next question is asked only once. So a bad network costs little. */
        private suspend fun failureOfAsking(question: suspend (mayRetry: Boolean) -> Unit): AlertFailure? =
            failureOf { question(!hasFailed) }.also { hasFailed = it?.isBrokenConnection == true }

        /** Asks which messages there are now, and loads the new ones. Each one is saved at once, because a first look can take minutes. */
        private suspend fun update(cell: Cell) {
            var listed = emptySet<String>()
            failureOfAsking { listed = server.messagesIn(cell, it) }?.let { problems[cell] = Problem(it, isListed = false); return }
            problems[cell] = Problem(noAnswer(), isListed = true)
            val now = clock.instant().epochSecond
            val saved = dao.messagesIn(cell.id)
            val replaced = saved.mapNotNull(::read).flatMap { it.references }.toSet()
            val changed = saved.map { row ->
                row.copy(
                    // For ever: when the newer message is gone, this one must not come back.
                    content = if (read(row)?.id in replaced) "" else row.content,
                    missingSince = if (row.name in listed) null else row.missingSince ?: now,
                )
            }
            dao.putMessages(changed - saved.toSet())

            var failure: AlertFailure? = null
            for (name in (listed - saved.map { it.name }.toSet()).shuffled()) {
                if (isOver) return
                val problem = failureOfAsking {
                    val message = server.message(name, cell, it)
                    dao.putMessages(listOf(rowOf(cell, name, message)))
                }
                // It will not become readable, so nobody has to load it again.
                if (problem == AlertFailure.UnreadableAnswer) dao.putMessages(listOf(rowOf(cell, name, message = null)))
                failure = failure ?: problem
            }
            // What the server does not list any more can be in one of the messages that are still missing.
            if (failure == null) dao.deleteMissing(cell.id, before = now - MISSING_FOR.seconds)
            if (failure == null) problems -= cell else problems[cell] = Problem(failure, isListed = true)
        }
    }

    /** All messages of one cell. */
    private inner class Messages(rows: List<AlertMessageRow>) {
        private val all = rows.mapNotNull { row -> read(row)?.let { it to (row.missingSince == null) } }
        private val current = all.map { it.first }.inForce().toSet()
        private val listed = all.filter { (message, isListed) -> isListed && message in current }.map { it.first }
        private val missing = all.filter { (message, isListed) -> !isListed && message in current }.map { it.first }

        val newest: Instant? = all.maxOfOrNull { it.first.sent }

        /**
         * The server can lose a message for a while, for example when it could not load it again. So a missing one counts until it has
         * been missing for some time, unless another message is about the same.
         */
        fun at(place: Place, zones: List<String>): List<Alert> = alerts.at(place, zones, listed, missing)

        fun cancelledAt(place: Place, zones: List<String>): Map<AlertKey, Instant> = buildMap {
            for ((cancel, _) in all.filter { (message, _) -> message.type == "Cancel" }) {
                val ended = all.map { it.first }.filter { it.id in cancel.references }
                alerts.at(place, zones, ended).forEach { put(it.key, cancel.sent) }
            }
        }
    }

    private fun rowOf(cell: Cell, name: String, message: CapMessage?) =
        AlertMessageRow(cell.id, name, message?.let { json.encodeToString(CapMessage.serializer(), it) }.orEmpty(), missingSince = null)

    private fun read(row: AlertMessageRow): CapMessage? =
        if (row.content.isEmpty()) null else json.readOrNull(CapMessage.serializer(), row.content)

    /** The codes of the countries of the places, and whether the server has their official alerts. */
    val countries: Flow<Map<String, Boolean>> = dao.observeCountries().map { rows -> rows.associate { it.code to it.isCovered } }

    /** That rarely changes, so it is asked for once a day. */
    suspend fun updateCountries(places: Collection<Place>): AlertFailure? {
        val now = clock.instant()
        val known = dao.observeCountries().first().filter { isNewer(Instant.ofEpochSecond(it.updatedAt), now, Duration.ofDays(1)) }
        val wanted = places.mapNotNull { it.countryCode?.uppercase() }.toSet()
        if (known.map { it.code }.containsAll(wanted)) return null
        return failureOf {
            val covered = server.countriesWithAlerts(wanted)
            dao.putCountries(wanted.map { AlertCountryRow(it, it in covered, clock.instant().epochSecond) })
        }
    }

    private companion object {
        /** At least two lists without it, because checks are 15 minutes apart or more. */
        val MISSING_FOR: Duration = Duration.ofMinutes(30)
    }
}
