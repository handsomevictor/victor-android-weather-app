package io.github.handsomevictor.weather

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.repo.AlertCoverage
import io.github.handsomevictor.weather.data.repo.AlertDetails
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.PendingNotification
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Instant

val paris = Place(1, isCurrentLocation = true, "Paris", "Île-de-France", "France", "FR", "Europe/Paris", GridPoint.of(48.8584, 2.2945))
val beijing = Place(2, isCurrentLocation = false, "北京", null, "中国", "CN", "Asia/Shanghai", GridPoint.of(39.9163, 116.3972))

/** Strong wind in Paris, orange, from the afternoon of December 23 until the next morning. */
fun alert(
    level: AlertLevel = AlertLevel.Orange,
    phenomenon: Phenomenon = Phenomenon.Wind,
    start: Instant = Instant.parse("2026-12-23T15:00:00Z"),
    end: Instant = Instant.parse("2026-12-24T05:00:00Z"),
    issuer: String = "Météo-France",
) = Alert(
    AlertKey(issuer, "75", phenomenon), level, "Paris", start, end,
    sourceTime = Instant.parse("2026-12-23T15:00:00Z"), issuerName = "Météo-France",
    texts = listOf(
        OfficialText(
            "fr-FR", headline = "Vent violent sur Paris.", description = "Rafales de 110 km/h.", instruction = "Limitez vos déplacements.",
        ),
    ),
    link = "https://vigilance.meteofrance.fr",
)

/** The alerts without any source or database: the test says what is there. */
class FakeAlerts : AlertRepository {
    /** What the app still owes the user, in this order. */
    val owed = mutableListOf<PendingNotification>()
    val known = MutableStateFlow<Map<String, AlertDetails>>(emptyMap())
    val checks = mutableListOf<CheckReason>()
    var outcome: CheckOutcome = CheckOutcome.Unchanged
    var expired = 0
    var end: Instant? = null
    var serious = false
    var test: Pair<AlertLevel?, Boolean>? = null

    /** What happens while a check is on its way. */
    var whileChecking: suspend (onSaved: suspend () -> Unit) -> Unit = {}

    /** The app dies before it can say that the notification was shown. */
    var diesBeforeConfirming = false
    private var revision = 0L

    override val isNeeded = MutableStateFlow(true)
    override val diagnostics = MutableStateFlow(AlertDiagnostics())

    /** What the rules have decided. At most one for each alert, like in the real one. */
    fun owe(alert: Alert, action: AlertAction, vararg places: Place = arrayOf(paris), soundsSince: Long = revision + 1) {
        owed.removeAll { it.alert.id == alert.id }
        owed += PendingNotification(alert, action, places.toList(), ++revision, soundsSince)
        known.value += alert.id to AlertDetails(alert, places.toList(), endedAt = if (action == AlertAction.Over) alert.end else null)
    }

    /** Its place was deleted. The result is what the repository owes when the user takes that back. */
    fun forget(alert: Alert): () -> Unit {
        val before = known.value
        val item = owed.firstOrNull { it.alert.id == alert.id }
        known.value -= alert.id
        owed.removeAll { it.alert.id == alert.id }
        return {
            known.value = before
            val details = before.getValue(alert.id)
            owed += item ?: PendingNotification(details.alert, AlertAction.Changed, details.places, revision)
        }
    }

    override fun active(place: Place): Flow<List<Alert>> =
        known.map { all -> all.values.filter { place in it.places && it.endedAt == null }.map { it.alert } }

    override fun alert(id: String): Flow<AlertDetails?> = known.map { it[id] }
    override fun coverage(place: Place): Flow<AlertCoverage?> =
        MutableStateFlow(if (place == paris) AlertCoverage.Official else AlertCoverage.BestEffort)

    override suspend fun check(reason: CheckReason, onSaved: suspend () -> Unit): CheckOutcome {
        checks += reason
        whileChecking(onSaved)
        return outcome
    }

    override suspend fun expire() {
        expired++
    }

    override suspend fun nextEnd(): Instant? = end
    override suspend fun hasSerious(): Boolean = serious
    override suspend fun pending(): List<PendingNotification> = owed.toList()
    override suspend fun confirm(notification: PendingNotification, isShown: Boolean) {
        check(!diesBeforeConfirming) { "The app was killed." }
        owed -= notification
    }

    override suspend fun setTestAlert(level: AlertLevel?, end: Instant, startAgain: Boolean) {
        test = level to startAgain
    }
}
