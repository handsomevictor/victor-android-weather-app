package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertRow
import io.github.handsomevictor.weather.data.local.AlertStateJson
import io.github.handsomevictor.weather.data.local.readOrNull
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertState
import kotlinx.serialization.json.Json
import java.time.Instant

/** One alert with everything that belongs to its notification. This is what the table "alerts" keeps. */
internal data class TrackedAlert(
    val state: AlertState,
    /** The places that the notification has to name, see [textOf]. */
    val places: String,
    /** Those that it names now. */
    val shownPlaces: String = "",
    /** See [PendingNotification]. */
    val revision: Long,
    val soundsSince: Long = revision,
    /**
     * What to do was handed out, and nobody has said that it is done. The app can have been killed before or after doing it. So nobody
     * knows what the phone shows, and it has to be put right once more.
     */
    val isUnconfirmed: Boolean = false,
) {
    /** What still has to be done. When only the places are others, the notification changes silently. */
    val action: AlertAction?
        get() = state.action ?: when {
            state.shownLevel != null && places != shownPlaces -> AlertAction.Changed
            isUnconfirmed -> if (state.isWanted) AlertAction.Changed else AlertAction.Over
            else -> null
        }

    /** What has to be saved before anybody is told what to do. A notification that may be gone counts as gone, so it can come back. */
    fun handedOut(): TrackedAlert = when (action) {
        null -> this
        AlertAction.Over -> copy(state = state.copy(shownLevel = null), isUnconfirmed = true)
        else -> copy(isUnconfirmed = true)
    }

    /**
     * What the app has to do, or null.
     *
     * @param all the places of the user, in the order of the app.
     */
    fun pending(all: List<Place>): PendingNotification? {
        val action = action ?: return null
        val ids = places.lines().mapNotNull { it.substringBefore(' ').toLongOrNull() }
        val named = all.filter { it.id in ids }
        // Its places were deleted a moment ago. The next comparison notices that too.
        if (named.isEmpty() && action != AlertAction.Over) return null
        return PendingNotification(state.alert, action, named, revision, soundsSince)
    }

    /**
     * The same alert, as it is known at [now].
     *
     * @param hasRisen it has begun or risen. A sound that the user has heard before, or that is still owed, is not enough for that.
     */
    fun next(state: AlertState, places: String, now: Instant, hasRisen: Boolean): TrackedAlert {
        if (state == this.state && places == this.places) return this
        val revision = maxOf(revision + 1, now.epochSecond)
        // One that is not confirmed can still be on the phone. Then its revision says that it was heard.
        val isDueNow = state.action?.sounds == true && this.state.action?.sounds != true && !isUnconfirmed
        val soundsSince = if (hasRisen || isDueNow) revision else soundsSince
        return copy(state = state, places = places, revision = revision, soundsSince = soundsSince)
    }

    /** The phone shows [notification] now, or has removed it. */
    fun confirmed(notification: PendingNotification): TrackedAlert {
        val shown = notification.alert
        // Since then something can have happened that needs a sound of its own. The user has not heard that yet.
        val isHeard = notification.action == AlertAction.Over || notification.revision >= soundsSince
        val next = if (isHeard) {
            state.done(notification.action, shown)
        } else {
            state.copy(shownLevel = maxOf(state.shownLevel ?: shown.level, shown.level))
        }
        val names = if (notification.action == AlertAction.Over) "" else textOf(notification.places)
        return copy(state = next, shownPlaces = names, isUnconfirmed = notification.revision < revision)
    }

    fun toRow(json: Json) =
        AlertRow(state.alert.id, json.encodeToString(AlertStateJson, state), places, shownPlaces, revision, soundsSince, isUnconfirmed)

    companion object {
        /** The id and the name, one place in each line. With another name the notification has to change. */
        fun textOf(places: List<Place>): String = places.joinToString("\n") { "${it.id} ${it.name}" }
    }
}

internal fun AlertRow.toTracked(json: Json): TrackedAlert? =
    json.readOrNull(AlertStateJson, state)?.let { TrackedAlert(it, places, shownPlaces, revision, soundsSince, isUnconfirmed) }
