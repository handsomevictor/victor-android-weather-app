package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.AlertMatchRow
import io.github.handsomevictor.weather.data.local.AlertRow
import io.github.handsomevictor.weather.data.local.PlacePosition
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.local.goingWith
import io.github.handsomevictor.weather.data.local.isAlertFor
import io.github.handsomevictor.weather.data.local.restored
import io.github.handsomevictor.weather.data.local.textOfCodes
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.testJson
import java.io.File
import java.time.Instant

internal val realZones = FrenchZones { File("src/main/assets/alert-zones-france.txt").readText() }

internal fun placeAt(id: Long, name: String, latitude: Double, longitude: Double, country: String? = "FR") =
    Place(id, isCurrentLocation = false, name, null, null, country, "Europe/Paris", GridPoint.of(latitude, longitude))

/** Notifications as a phone shows them, with the rule for sounds that [PendingNotification] explains. */
internal class Notifications {
    /** By the id of the alert. */
    val shown = mutableMapOf<String, PendingNotification>()

    /** What went away together with its place. */
    private val withdrawn = mutableMapOf<String, PendingNotification>()

    /** Everything that was heard since the last [takeSounds]. */
    private val sounds = mutableListOf<PendingNotification>()

    fun takeSounds(): List<PendingNotification> = sounds.toList().also { sounds.clear() }

    /** The app does not know the other alerts any more. */
    fun keepOnly(known: Set<String>) {
        val gone = shown - known
        shown -= gone.keys
        withdrawn += gone
    }

    fun show(item: PendingNotification) {
        val id = item.alert.id
        val last = shown[id] ?: withdrawn.remove(id)
        if (item.action == AlertAction.Over) {
            shown -= id
            return
        }
        // The user has removed it. Only a higher level brings it back.
        if (item.action == AlertAction.Changed && last == null) return
        val isHeard = last != null && last.revision >= item.soundsSince
        if (item.action.sounds && !isHeard) sounds += item
        shown[id] = item
    }
}

/** The app without sources and without a database. Everything is written as text and read again, as with a real restart. */
internal class SmallApp(vararg places: WatchedPlace) {
    var places = places.toList()
    var minimum = AlertLevel.Orange
    var now: Instant = Instant.parse("2026-12-23T12:00:00Z")
    var matches = emptySet<AlertMatchRow>()
        private set
    val phone = Notifications()
    private var rows = emptyList<AlertRow>()

    /** Shown on the phone, and the app was killed before it could write that down. It cannot know what the user has heard. */
    val unconfirmed = mutableSetOf<String>()

    val known: List<TrackedAlert> get() = rows.map { checkNotNull(it.toTracked(testJson)) }
    val pending: List<PendingNotification> get() = known.mapNotNull { known -> known.pending(places.map { it.place }) }

    fun learn(answers: AlertAnswers = AlertAnswers()): AlertComparison {
        val comparison = AlertComparison(known, matches, places, minimum, answers, realZones, now)
        rows = comparison.alerts.map { it.toRow(testJson) }
        matches = comparison.matches
        return comparison
    }

    /** What SavedPlaceDao does. The result takes it back. */
    fun delete(place: WatchedPlace): () -> Unit {
        val all = places
        places = all - place
        val stillThere = places.filter { it.position == place.position }.map {
            PlaceRow(
                id = it.place.id, isCurrentLocation = false, name = "", region = null, country = null, countryCode = null, timezone = "UTC",
                gridId = it.position, sortOrder = 0, updatedAt = 0, exactZones = textOfCodes(it.zones),
            )
        }
        val going = matches.goingWith(PlacePosition(place.place.id, place.position), stillThere)
        matches = matches - going.toSet()
        val gone = rows.filter { row -> going.any { it.alertId == row.id } && matches.none { it.alertId == row.id } }
        rows = rows - gone.toSet()
        return {
            places = all
            rows = rows + gone.map { it.restored() }
            matches = matches + going
        }
    }

    /** @return false when the app was killed after showing the notification number [killedAt] and before saying so. */
    fun post(killedAt: Int? = null): Boolean {
        phone.keepOnly(rows.map { it.id }.toSet())
        // As OfficialAlerts.pending() saves it.
        val items = pending
        rows = known.map { it.handedOut().toRow(testJson) }
        for ((index, item) in items.withIndex()) {
            phone.show(item)
            val isShown = item.action != AlertAction.Over
            if (index == killedAt) {
                if (isShown) unconfirmed += item.alert.id
                return false
            }
            // A quiet change says nothing about the sound that was owed before it.
            if (isShown && known.none { it.state.alert.id == item.alert.id && it.state.isQuiet }) unconfirmed -= item.alert.id
            rows = known.map { if (it.state.alert.id == item.alert.id) it.confirmed(item).toRow(testJson) else it.toRow(testJson) }
        }
        return true
    }

    /** The alerts at a place, as its page shows them. */
    fun at(place: WatchedPlace): List<Alert> = known.map { it.state }
        .filter { it.endedAt == null && AlertMatchRow(place.position, it.alert.id) in matches && isAlertFor(place.zones, it.alert.id) }
        .map { it.alert }
}
