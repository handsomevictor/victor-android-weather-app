package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** What made the app look for alerts. */
enum class CheckReason {
    Periodic,

    /** A little after the times at which Météo-France publishes. */
    FixedTime,

    /** Along with a refresh of the widgets, in the same network window. */
    WidgetRefresh,
    AppOpened,

    /** A place was added, deleted or has moved, or the user has changed a setting of the alerts. */
    PlacesChanged,

    /** The user has asked for it. */
    Manual,
}

sealed interface CheckOutcome {
    /** Something is new, has changed or is over. */
    data object Updated : CheckOutcome

    data object Unchanged : CheckOutcome

    /** No source has answered for at least one place. Known alerts stay as they are. */
    data class Failed(val reason: AlertFailure) : CheckOutcome

    /** There is no place to look at. Nothing was requested, and there is no line in the log. */
    data object NothingToCheck : CheckOutcome
}

/** Who can say something about the alerts at a place. */
enum class AlertCoverage {
    /** France: directly from Météo-France. */
    Official,

    /** Official alerts too, but through a server without any guarantee. */
    BestEffort,
    None,
}

/** For the page of one alert. */
data class AlertDetails(
    val alert: Alert,
    /** The places of the user that it concerns, in the order of the app. */
    val places: List<Place>,
    /** Null while it is in force or still ahead. */
    val endedAt: Instant?,
)

/**
 * A notification that still has to be shown, changed or removed.
 *
 * It is saved together with the state of its alert, so it is not lost when the app is killed. There is at most one for each
 * alert: a newer change takes the place of an older one, and a sound that is still owed stays owed.
 *
 * The app can also be killed after showing the notification and before [AlertRepository.confirm]. So put [revision] into the
 * extras of the notification. When the phone already shows this alert with a revision of at least [soundsSince], show it without
 * a sound. Then nothing sounds twice.
 */
data class PendingNotification(
    val alert: Alert,
    val action: AlertAction,
    /** The places that it concerns, with alerts switched on, in the order of the app. Can be empty when it is [AlertAction.Over]. */
    val places: List<Place>,
    /** A higher one for every change of the same alert. */
    val revision: Long,
    /**
     * The revision with which the sound became due that is still owed. It can be older than [revision]: only the times of a new alert
     * have changed since then, for example.
     */
    val soundsSince: Long = revision,
)

/**
 * The official alerts for the places of the user. The screens read the flows, which come from the database, and never wait for
 * the network. [check] asks the sources and saves.
 */
interface AlertRepository {
    /**
     * What is in force or still ahead at [place], the most serious first. Alerts below the level of the user are included, and
     * also those of a place without notifications. A test alert is not. An alert leaves the list in the minute in which it ends.
     */
    fun active(place: Place): Flow<List<Alert>>

    /** One alert for its own page. It stays for some days after its end. Null when it is not known. */
    fun alert(id: String): Flow<AlertDetails?>

    /** Null as long as it is not known. */
    fun coverage(place: Place): Flow<AlertCoverage?>

    /** Alerts are switched on, for at least one place. Otherwise no check has to be planned. */
    val isNeeded: Flow<Boolean>

    /**
     * Asks the sources and saves what has changed, together with the notifications for it. Call [pending] afterwards.
     *
     * In the background it looks at the places with alerts switched on. While the app is open it looks at the other places too,
     * because the app shows alerts also without notifications: [CheckReason.AppOpened], [CheckReason.PlacesChanged] and
     * [CheckReason.Manual]. It never throws, except when it is cancelled. Callers at the same time are served one after the
     * other, with one request.
     *
     * @param onSaved is called when a part of the answers is saved, while another source is still asked. That one can take minutes.
     */
    suspend fun check(reason: CheckReason, onSaved: suspend () -> Unit = {}): CheckOutcome

    /**
     * Without any network: ends the alerts whose own end has passed, and lowers those whose highest level is over. Call [pending]
     * afterwards.
     */
    suspend fun expire()

    /** When [expire] has something to do the next time. */
    suspend fun nextEnd(): Instant?

    /** There is an orange or red alert at a place with alerts switched on, now or still ahead. Then a check every 15 minutes. */
    suspend fun hasSerious(): Boolean

    /** What still has to be done to the notifications, in this order. Also after a start of the app or of the phone. */
    suspend fun pending(): List<PendingNotification>

    /**
     * The notification is done. Do not confirm one that the phone does not take, for example without the permission.
     *
     * @param isShown the phone shows it now, so this was the time when the user was told. False when there was nothing to show: it
     *   had to go away, or it has changed after the user had removed it.
     */
    suspend fun confirm(notification: PendingNotification, isShown: Boolean)

    val diagnostics: Flow<AlertDiagnostics>

    /**
     * Makes, changes or ends an alert of the issuer "test" at the first place, also when alerts are switched off there. It goes
     * through the same rules, tables and notifications as a real one and touches none of them. [active], [hasSerious] and
     * [diagnostics] do not know it, but [alert], [pending] and [nextEnd] do. Without any place nothing happens.
     *
     * @param level null ends it.
     * @param end when it ends by itself.
     * @param startAgain forget the last test first, so that it counts as new and makes a sound.
     */
    suspend fun setTestAlert(level: AlertLevel?, end: Instant, startAgain: Boolean = false)
}
