package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import java.time.Duration
import java.time.Instant

/** The way by which the data came. It is not the issuer of the alert. */
enum class AlertProvider {
    /** The public archive of Météo-France on data.gouv.fr. Needs no key. */
    VigilanceArchive,

    /** The API of Météo-France, only with the key of the user. */
    VigilanceApi,

    /** The public alert server of KDE. */
    PublicAlertServer,
}

/** Why a provider could not be used. */
enum class AlertFailure {
    /** The phone has no network. */
    NoConnection,

    /** There is a network, but no answer from the source. */
    Unreachable,
    SourceError,

    /** Not asked, because it has asked for a pause or because of our own limits. */
    Paused,
    UnreadableAnswer,

    /** It has answered, but a newer bulletin should be there since long. */
    TooOld,

    /** The key of the user was refused. See [MeteoFranceAccess]. */
    KeyRefused,
    ;

    val isBrokenConnection: Boolean get() = this == NoConnection || this == Unreachable
}

/** Runs a request. Null when it has worked. */
internal suspend fun failureOf(request: suspend () -> Unit): AlertFailure? {
    val result = refreshing {
        request()
        RefreshResult.Updated
    }
    return (result as? RefreshResult.Failed)?.let { AlertFailure.valueOf(it.reason.name) }
}

/** One line of the log. */
data class CheckRecord(
    val time: Instant,
    val reason: CheckReason,
    val outcome: CheckOutcome,
    /** Who has answered. */
    val providers: List<AlertProvider>,
    /** Who could not be used, also when another one has taken its place. */
    val failures: Map<AlertProvider, AlertFailure>,
    /** The time that the source gives for its newest data. */
    val sourceTime: Instant?,
)

/** One alert, and how it has reached the user. The times are those of the last time that the user had to hear of it. */
data class AlertDetection(
    val alertId: String,
    /** What happened to it last, besides its end. Only [AlertAction.Over] when nothing else is known. */
    val action: AlertAction,
    val level: AlertLevel,
    val phenomenon: Phenomenon,
    val areaName: String,
    /** When the source published it. */
    val sourceTime: Instant,
    /** When the app saw it first. */
    val detectedAt: Instant,
    /** When the first notification went out that says it. Null when there was none, for example because of its level, or not yet. */
    val notifiedAt: Instant?,
    /** Between the source and the app. Null when the app did not look at this place before, because then it says nothing. */
    val delay: Duration?,
    /**
     * What its page shows. Null when there is no page: nobody has a place there any more, or a later alert of the same kind in the same
     * area has taken it.
     */
    val alert: Alert? = null,
    /** A source has said that it is over. */
    val isOver: Boolean = action == AlertAction.Over,
    /** Those of the user that it concerns. Empty when that is not known any more. */
    val places: List<Place> = emptyList(),
)

/** Whether the alerts arrive in time. Tests are not counted. */
data class AlertDiagnostics(
    val lastSuccess: Instant? = null,
    /** The newest ones, the newest first. */
    val checks: List<CheckRecord> = emptyList(),
    /** The newest alerts, the newest first. */
    val detections: List<AlertDetection> = emptyList(),
    /**
     * How long the phone has waited before each check in the background, during [INTERVALS_OF]. It starts with the check before,
     * whoever caused that one, because every check moves the next one. A check of the user cuts such a time short, so it says nothing
     * about what is usual. Neither do two checks at nearly the same moment.
     */
    val medianInterval: Duration? = null,
    /**
     * The longest time without a check, whoever has ended it. Whoever looks at this has opened the app, and that is a check: it must
     * not hide that there was none before. Also the time since the last check, because the next one is at least that late.
     */
    val longestInterval: Duration? = null,
    /** Who has answered the last time. Null when there was no such place yet. */
    val providerInFrance: AlertProvider? = null,
    val providerElsewhere: AlertProvider? = null,
) {
    companion object {
        /** So many checks are listed. */
        const val CHECKS = 20
        const val DETECTIONS = 10
        val INTERVALS_OF: Duration = Duration.ofHours(24)
    }
}
