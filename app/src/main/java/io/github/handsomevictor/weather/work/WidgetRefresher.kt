package io.github.handsomevictor.weather.work

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.core.hasNetwork
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.core.speaksLikePhone
import io.github.handsomevictor.weather.data.local.RefreshLogDao
import io.github.handsomevictor.weather.data.local.RefreshLogRow
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.repo.CacheLifetime
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.key
import io.github.handsomevictor.weather.widget.Widgets
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/** Why a place is refreshed, and how old the data may be to stay. */
enum class RefreshTrigger(val maxAge: Duration) {
    /** The regular one. Less than half an hour, the shortest interval in the settings, because it is never exactly on time. */
    Hourly(Duration.ofMinutes(20)),
    BeforeRain(Duration.ofMinutes(10)),
    Reconnected(Duration.ofMinutes(10)),
    WidgetAdded(Duration.ofHours(1)),
    AppOpened(Duration.ZERO),

    /** The user has pulled the page down, or tapped on "Try again". */
    Pulled(Duration.ZERO),
    ;

    /** The others show whether the phone lets the app work in the background. */
    val isInApp: Boolean get() = this == AppOpened || this == Pulled
}

enum class RefreshOutcome {
    Updated,
    StillFresh,

    /** The phone was never located and there is no saved place. */
    NoPlace,

    /** The phone has no network. */
    NoConnection,

    /** There is a network, but no answer from the source. */
    Unreachable,
    SourceError,
    Paused,
    UnreadableAnswer,
    ;

    val succeeded: Boolean get() = this == Updated || this == StillFresh
    val isBrokenConnection: Boolean get() = this == NoConnection || this == Unreachable
}

/** What the page of a place shows about refreshing. [outcome] is that of the last one, null before the first has ended. */
data class RefreshStatus(val running: List<RefreshTrigger> = emptyList(), val outcome: RefreshOutcome? = null)

/**
 * Refreshes the places, each one by itself: when one fails, the others are not touched.
 *
 * The widgets show the place where the phone is, or the first saved one. For that place, a refresh goes on after
 * the forecast has come: log, widgets, and the plan for the next one.
 */
@Singleton
class WidgetRefresher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val places: PlaceRepository,
    private val weather: WeatherRepository,
    private val log: RefreshLogDao,
    private val widgets: Widgets,
    private val schedule: WidgetSchedule,
    private val clock: Clock,
) {
    private val planning = Mutex()
    private val statuses = MutableStateFlow<Map<Long, RefreshStatus>>(emptyMap())

    /** So long a page waits for its weather. Shorter in tests. */
    internal var patience = 20.seconds

    /** @param place the [key] of a place. */
    fun status(place: Long): Flow<RefreshStatus> = statuses.map { it.of(place) }.distinctUntilChanged()

    /**
     * Refreshes the place of the widgets. Runs also without any widget.
     *
     * @param inApp the app is on the screen. Its page shows more than a widget does. One request serves both.
     */
    suspend fun refresh(trigger: RefreshTrigger, inApp: Boolean = false): RefreshOutcome {
        val detail = if (inApp) ForecastDetail.Full else ForecastDetail.Widget
        val outcome = loading { refreshOfWidgets(trigger, detail) }
        finish(trigger, outcome)
        return outcome
    }

    private suspend fun refreshOfWidgets(trigger: RefreshTrigger, detail: ForecastDetail): RefreshOutcome {
        val mayBeHere = places.ofWidgets().key == HERE
        val here = if (mayBeHere) refreshHere(trigger, detail, trigger.maxAge) else RefreshOutcome.NoPlace
        val saved = if (here == RefreshOutcome.NoPlace) places.ofWidgets() else null
        return if (saved == null) here else refreshSaved(saved, trigger, detail, trigger.maxAge)
    }

    /** A widget without weather says that it is loading. All others keep what they show, so nothing on the home screen moves for a usual refresh. */
    private suspend fun loading(refresh: suspend () -> RefreshOutcome): RefreshOutcome {
        if (widgets.haveNothing()) redraw(refreshing = true)
        var outcome: RefreshOutcome? = null
        try {
            return refresh().also { outcome = it }
        } finally {
            widgets.stopLoading()
            // Somebody has stopped it, so nothing else draws the widgets again.
            if (outcome == null) withContext(NonCancellable) { widgets.update() }
        }
    }

    /** Refreshes one page of the app. Without a [place] it looks for the phone. */
    suspend fun refresh(place: Place?, trigger: RefreshTrigger, maxAge: Duration = trigger.maxAge): RefreshOutcome =
        refreshPage(place, trigger, maxAge, mayRetry = true)

    private suspend fun refreshPage(place: Place?, trigger: RefreshTrigger, maxAge: Duration, mayRetry: Boolean): RefreshOutcome {
        suspend fun refresh() = if (place == null || place.isCurrentLocation) {
            refreshHere(trigger, ForecastDetail.Full, maxAge)
        } else {
            refreshSaved(place, trigger, ForecastDetail.Full, maxAge, mayRetry)
        }
        val outcome = if (place.key == places.ofWidgets().key) loading(::refresh) else refresh()
        if (place.key == places.ofWidgets().key) finish(trigger, outcome)
        return outcome
    }

    /**
     * The app has come to the screen, or the network is back: first the page that the user sees, then the others when
     * they are old. Nobody waits until the phone is found, because that can take half a minute.
     *
     * @param shown the [key] of the place that the user sees. Null means the first one.
     */
    suspend fun refreshAll(trigger: RefreshTrigger, shown: Long?) = coroutineScope {
        val all = places.all.first()
        val visible = shown ?: all.firstOrNull().key
        val (first, others) = all.filterNot { it.isCurrentLocation }.partition { it.key == visible }
        val old = maxOf(trigger.maxAge, CacheLifetime.Forecast.duration)
        val seen = first.map { refresh(it, trigger) }
        launch { refresh(all.firstOrNull { it.isCurrentLocation }, trigger, if (visible == HERE) trigger.maxAge else old) }
        // One after the other. A page that is opened now has to wait for one request at most, not for all of them.
        launch {
            var hasFailed = seen.any { it.isBrokenConnection }
            for (place in others) {
                // Only Android knows whether there is no network, or no way to this one place. The others are asked for when their
                // page is opened, or when the network is back.
                if (hasFailed && !context.hasNetwork()) break
                // The user can have deleted it while the others were on their way.
                if (places.all.first().none { it.key == place.key }) continue
                // After a failure the next one is asked only once. So a bad network costs little.
                val outcome = refreshPage(place, trigger, old, mayRetry = !hasFailed)
                if (outcome != RefreshOutcome.StillFresh) hasFailed = outcome.isBrokenConnection
            }
        }
    }

    /** The user has opened this page. Its weather can be old when the app was on the screen for a long time. */
    suspend fun refreshWhenOld(place: Place) {
        if (statuses.value.of(place.key).running.isNotEmpty() || weather.isFresh(place.point)) return
        refresh(place, RefreshTrigger.AppOpened, CacheLifetime.Forecast.duration)
    }

    private suspend fun refreshHere(trigger: RefreshTrigger, detail: ForecastDetail, maxAge: Duration) = tracked(HERE, trigger) {
        val background = detail == ForecastDetail.Widget
        weather.refreshCurrentLocation(detail, background, maxAge).result?.outcome() ?: RefreshOutcome.NoPlace
    }

    private suspend fun refreshSaved(
        place: Place, trigger: RefreshTrigger, detail: ForecastDetail, maxAge: Duration, mayRetry: Boolean = true,
    ) = tracked(place.key, trigger) { weather.refresh(place, detail, maxAge, mayRetry).outcome() }

    /** Tells the page of the [place] that a refresh is running, and what has come of it. */
    private suspend fun tracked(place: Long, trigger: RefreshTrigger, refresh: suspend () -> RefreshOutcome): RefreshOutcome = coroutineScope {
        fun change(new: (RefreshStatus) -> RefreshStatus) = statuses.update { it + (place to new(it.of(place))) }
        change { it.copy(running = it.running + trigger) }
        val waits = AtomicBoolean(true)
        fun end(outcome: RefreshOutcome?) {
            val waited = waits.getAndSet(false)
            change { RefreshStatus(if (waited) it.running - trigger else it.running, outcome ?: it.outcome) }
        }

        // Looking for the phone can take half a minute, and so can a network that never answers. The page does not wait for
        // that: it offers to try again. This refresh goes on, and shows its weather when it finds some after all.
        val patient = launch {
            delay(patience)
            val isLost = place == HERE && places.all.first().none { it.isCurrentLocation }
            end(if (isLost) RefreshOutcome.NoPlace else if (context.hasNetwork()) RefreshOutcome.Unreachable else RefreshOutcome.NoConnection)
        }
        var outcome: RefreshOutcome? = null
        try {
            refresh().also { outcome = it }
        } finally {
            // Waiting for it to end, so that it does not have the last word.
            withContext(NonCancellable) { patient.cancelAndJoin() }
            end(outcome)
        }
    }

    private fun Map<Long, RefreshStatus>.of(place: Long) = this[place] ?: RefreshStatus()

    /** The place of the widgets was refreshed. */
    private suspend fun finish(trigger: RefreshTrigger, outcome: RefreshOutcome) {
        val kind = RefreshTrigger.entries.filter { it.isInApp == trigger.isInApp }.map { it.name }
        log.add(RefreshLogRow(time = clock.instant().epochSecond, trigger = trigger.name, outcome = outcome.name), KEEP, kind)
        redraw(running = WidgetSchedule.RAIN.takeIf { trigger == RefreshTrigger.BeforeRain })
        // Only in case that the phone has thrown it away.
        if (trigger == RefreshTrigger.AppOpened) plan { schedule.start() }
        if (outcome.isBrokenConnection && trigger != RefreshTrigger.Reconnected) plan { schedule.refreshWhenConnected() }
    }

    /**
     * Plans something for the widgets when there are any, and stops everything when there are none. The last one can go away
     * while a refresh is running: a plan that comes a moment later would wake up the phone for nothing, and nobody would stop it.
     */
    private suspend fun plan(work: suspend () -> Unit) = planning.withLock {
        if (widgets.exist()) work()
        if (!widgets.exist()) schedule.stop()
    }

    /** After a refresh, and when the interval or the clock was changed. */
    suspend fun planNextRefresh() = plan { schedule.alignNextHour() }

    /**
     * Draws the saved data again, and plans when it has to be drawn the next time.
     *
     * @param running the name of the work that calls this.
     * @param refreshing a refresh follows at once. A widget without data then shows that it is loading.
     */
    suspend fun redraw(running: String? = null, refreshing: Boolean = false) {
        val content = widgets.update(refreshing = refreshing) ?: return
        plan {
            schedule.redrawAt(nextRedraw(clock.instant(), content.changesAt, midnightIn()), running)
            if (content.rainIsNear) schedule.refreshBeforeRain(running)
        }
    }

    /** New widgets were added, or the phone has started again. */
    suspend fun onWidgetsAppeared() {
        plan { schedule.start() }
        // Android reports the same widget several times within seconds, for example whenever WorkManager
        // switches one of its parts on. One refresh is enough.
        val last = log.observe().first().firstOrNull { it.trigger == RefreshTrigger.WidgetAdded.name }
        val refresh = last == null || Duration.between(Instant.ofEpochSecond(last.time), clock.instant()).abs() > JUST_NOW
        redraw(refreshing = refresh)
        if (refresh) plan { schedule.refreshNow() }
    }

    /** The clock or the time zone was changed. A plan that was made before can now be far in the future. */
    suspend fun onClockChanged() {
        redraw()
        planNextRefresh()
    }

    /** The last widget of one kind was removed. */
    suspend fun onWidgetsRemoved() = plan {}

    /** When the app writes the date itself, it has to change it at midnight. */
    private fun midnightIn(): ZoneId? = if (context.inAppLanguage().speaksLikePhone()) null else ZoneId.systemDefault()

    private fun RefreshResult.outcome(): RefreshOutcome = when (this) {
        RefreshResult.Updated -> RefreshOutcome.Updated
        RefreshResult.StillFresh -> RefreshOutcome.StillFresh
        is RefreshResult.Failed -> when (reason) {
            FailureReason.NoConnection -> RefreshOutcome.NoConnection
            FailureReason.Unreachable -> RefreshOutcome.Unreachable
            FailureReason.SourceError -> RefreshOutcome.SourceError
            FailureReason.Paused -> RefreshOutcome.Paused
            FailureReason.UnreadableAnswer -> RefreshOutcome.UnreadableAnswer
        }
    }

    companion object {
        /** So many refreshes are shown in the settings. */
        const val KEEP = 10
        private val JUST_NOW: Duration = Duration.ofMinutes(1)
    }
}
