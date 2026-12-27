package io.github.handsomevictor.weather.work

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.repo.AlertChoices
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.SAME_CHECK
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertTransport
import io.github.handsomevictor.weather.notify.AlertNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The first [AlertTransport]: the phone asks the sources again and again. One check from beginning to end is asking, telling
 * the user, and planning the next one.
 */
@Singleton
class AlertPolling @Inject constructor(
    private val alerts: AlertRepository,
    private val settings: AlertSettings,
    private val places: PlaceRepository,
    private val notifier: AlertNotifier,
    private val schedule: AlertSchedule,
    private val clock: Clock,
    @param:AppScope private val scope: CoroutineScope,
) : AlertTransport {
    private var following: Job? = null

    /** One check waits for the other, so that it knows whether there is still something to ask. */
    private val checking = Mutex()

    /** When the last successful check of this process has ended. */
    private var answeredAt = Instant.MIN

    /** Otherwise a slow check could stop what the user has switched on in the meantime. */
    private val planning = Mutex()

    /** From the first page of the app on: every change of the places and of the settings counts at once. */
    override fun start() {
        if (following?.isActive == true) return
        following = scope.launch {
            val positions = places.all.map { places -> places.map { it.id to it.point } }
            val wanted = combine(settings.choices, positions, ::Wanted).distinctUntilChanged()
            // Taken first, so that nothing is lost that the user changes in the meantime.
            val known = wanted.first()
            restore()
            // A check can take a minute. What follows without any answer shows at once, for example that a place was deleted.
            launch {
                var before = known
                wanted.dropWhile { it == known }.collect { now ->
                    if (now.takesTestFrom(before)) alerts.setTestAlert(level = null, end = clock.instant())
                    before = now
                    settle()
                }
            }
            wanted.dropWhile { it == known }.conflate().collect { check(CheckReason.PlacesChanged) }
        }
    }

    /** What the user wants to be told about. */
    private data class Wanted(val choices: AlertChoices, val positions: List<Pair<Long, GridPoint>>) {
        /**
         * The user does not want notifications of its place any more, which is the first one. The real alerts go away by the rules. But
         * those let a test live also where alerts are off, because the user can send one there.
         */
        fun takesTestFrom(before: Wanted): Boolean {
            val place = before.positions.firstOrNull()?.first ?: return false
            val isDeleted = positions.none { (id, _) -> id == place }
            return isDeleted || (before.choices.isOnFor(place) && !choices.isOnFor(place))
        }
    }

    override fun stop() {
        following?.cancel()
        scope.launch {
            schedule.stopChecks()
            schedule.planEnd(null)
        }
    }

    /** @param running the name of the work that calls this. */
    suspend fun check(reason: CheckReason, running: String? = null): CheckOutcome {
        // The sources can take a minute, and something can still be owed from before.
        notifier.post()
        val outcome = checking.withLock { if (reason.canWait() && isJustAnswered()) CheckOutcome.Unchanged else ask(reason) }
        // After the answer: the source may know that an alert goes on. Without an answer it is over at its end.
        settle()
        plan(justChecked = outcome.isAnswer, running)
        return outcome
    }

    private suspend fun ask(reason: CheckReason): CheckOutcome =
        alerts.check(reason, onSaved = notifier::post).also { if (it.isAnswer) answeredAt = clock.instant() }

    /** Both can be due in the same second as another check. A fixed time is never left out, and neither is a check for the user. */
    private fun CheckReason.canWait() = this == CheckReason.Periodic || this == CheckReason.WidgetRefresh

    private fun isJustAnswered() = clock.instant().let { it >= answeredAt && it < answeredAt.plus(SAME_CHECK) }

    private val CheckOutcome.isAnswer get() = this is CheckOutcome.Updated || this is CheckOutcome.Unchanged

    /**
     * After a start of the app or of the phone, and when the user may have changed something in the settings of the phone.
     * Alarms are gone after a restart. Notifications too, but the user has already heard those: only what was never shown comes now.
     */
    suspend fun restore() {
        settle()
        plan(justChecked = false)
    }

    /** Without any network. */
    private suspend fun settle() {
        alerts.expire()
        notifier.post()
    }

    /** What was planned with the old clock can now be far in the future. The same is true for the end of a notification. */
    suspend fun onClockChanged() {
        notifier.showAgain()
        plan(justChecked = true)
    }

    /** The same way as a real alert, from the rules to the notification. It ends by itself. */
    suspend fun sendTest() = setTest(maxOf(AlertLevel.Orange, settings.choices.first().minimumLevel), startAgain = true)

    /** @param level null ends the test. */
    suspend fun setTest(level: AlertLevel?, startAgain: Boolean = false) {
        alerts.setTestAlert(level, end = clock.instant() + TEST_DURATION, startAgain)
        notifier.post()
        plan(justChecked = false)
    }

    private suspend fun plan(justChecked: Boolean, running: String? = null) = planning.withLock {
        if (alerts.isNeeded.first()) {
            val chosen = settings.choices.first().interval.duration
            schedule.planChecks(if (alerts.hasSerious()) minOf(chosen, SERIOUS) else chosen, justChecked, running)
        } else {
            schedule.stopChecks()
        }
        // Also without any checks: a test ends too.
        schedule.planEnd(alerts.nextEnd(), running)
    }

    companion object {
        /** While an orange or red alert is in force. */
        val SERIOUS: Duration = Duration.ofMinutes(15)
        val TEST_DURATION: Duration = Duration.ofMinutes(10)
    }
}
