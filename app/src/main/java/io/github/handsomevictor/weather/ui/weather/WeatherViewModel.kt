package io.github.handsomevictor.weather.ui.weather

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.stateNow
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.key
import io.github.handsomevictor.weather.ui.components.withTime
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.work.AlertPolling
import io.github.handsomevictor.weather.work.RefreshOutcome
import io.github.handsomevictor.weather.work.RefreshStatus
import io.github.handsomevictor.weather.work.RefreshTrigger
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject

/** The page of one place. */
@Immutable
data class WeatherState(
    /** Null as long as the phone was not found. */
    val place: Place?,
    /** The name of the place. */
    val title: String,
    /** "My location · Updated 13:05 · no connection" */
    val subtitle: String?,
    val content: WeatherContent,
    /** A refresh is running, and the user waits for none. One sign that something happens is enough. */
    val isUpdating: Boolean = false,
    /** The user has pulled the page down and waits. */
    val isPulled: Boolean = false,
    /** The last refresh that has ended brought nothing. */
    val hasFailed: Boolean = false,
)

@Immutable
sealed interface WeatherContent {
    data class Loaded(val page: WeatherPage) : WeatherContent

    /** Nothing is saved yet, but it is on its way. */
    data object Loading : WeatherContent

    /** Nothing is saved, and nothing could be loaded. */
    data class Problem(@param:StringRes val text: Int) : WeatherContent

    /** The app does not know any place, and the user has not allowed it to look for one. */
    data object NeedsLocation : WeatherContent
}

/** Every place has its own page, with its own weather, refreshes and errors. A page is named by the [key] of its place. */
@HiltViewModel
class WeatherViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val refresher: WidgetRefresher,
    private val alerts: AlertPolling,
    private val clock: Clock,
    @param:AppScope private val scope: CoroutineScope,
    val open: OpenPlace,
    private val allPlaces: PlaceRepository,
    private val weather: WeatherRepository,
    private val settings: Settings,
) : ViewModel() {
    private val languages = MutableStateFlow(context.resources.configuration.locales[0])

    /** Goes on while the list of places is open: what was deleted there must not appear here again. */
    private val places: StateFlow<List<Place>?> = allPlaces.all.stateIn(viewModelScope, SharingStarted.Lazily, null)

    private val states = HashMap<Long, StateFlow<WeatherState?>>()

    /**
     * Never empty: without any place, the page of the current location asks for it. Null until the page that is
     * opened first is ready, so that nothing empty is on the screen. That takes a few milliseconds.
     */
    val pages: StateFlow<List<Long>?> = places.filterNotNull()
        .map { all -> all.map { it.key }.ifEmpty { listOf(HERE) } }
        .distinctUntilChanged()
        .mapLatest { pages ->
            state(open.firstOf(pages)).first { it != null }
            pages
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** The moving sky behind the weather. */
    val showsSky: StateFlow<Boolean> = settings.showsSky.stateNow(viewModelScope)

    /** The line of the chart is drawn once, when the first chart appears. */
    var chartWasShown = false

    init {
        viewModelScope.launch {
            combine(pages.filterNotNull(), open.wanted) { pages, _ -> open.firstOf(pages) }.collectLatest { page ->
                state(page).first { it != null }
                open.onReady(page)
            }
        }
        // The weather of a page can be old when the app was on the screen for a long time.
        viewModelScope.launch {
            open.shown.collect { page -> place(page)?.let { scope.launch { refresher.refreshWhenOld(it) } } }
        }
    }

    /** The weather of one page. Null until the database has answered. */
    fun state(page: Long): StateFlow<WeatherState?> = states.getOrPut(page) {
        places.filterNotNull().map { all -> all.firstOrNull { it.key == page } }
            // A saved place that was deleted keeps its last state until its page is gone.
            .filter { it != null || page == HERE }
            .distinctUntilChanged()
            .flatMapLatest { place ->
                combine(
                    if (place == null) flowOf(null) else weather.weather(place.point),
                    refresher.status(page), clock.minutes(), languages, settings.units,
                ) { data, status, _, _, units ->
                    weatherState(context.inAppLanguage(), place, data, status, clock.instant(), hasLocation(), units)
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    /**
     * Keeps the weather of all [pages] ready while the screen is visible, so that it is there in the first frame,
     * however fast the user swipes. One page after the other, not to slow down the first moments.
     */
    suspend fun keepReady(pages: List<Long>): Unit = coroutineScope {
        for (page in pages) {
            launch { state(page).collect {} }
            state(page).first { it != null }
        }
    }

    /** Goes on when the app is closed. */
    fun refresh(page: Long) {
        scope.launch { refresher.refresh(place(page), RefreshTrigger.Pulled) }
        // By itself, because it is about all places and can take longer. Its page in the settings shows how it went.
        scope.launch { alerts.check(CheckReason.Manual) }
    }

    /** Also when the app is opened: the language of the phone can have changed in the meantime. */
    fun onLanguage(locale: Locale) {
        languages.value = locale
        // The widgets show a name, too.
        scope.launch { if (allPlaces.translateNames()) refresher.redraw() }
    }

    override fun onCleared() = open.onReady(null)

    private fun place(page: Long?) = places.value?.firstOrNull { it.key == page }

    private fun hasLocation() = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
}

internal fun weatherState(
    context: Context,
    place: Place?,
    weather: PlaceWeather?,
    status: RefreshStatus,
    now: Instant,
    hasLocation: Boolean,
    units: Units = Units(),
    phone: ZoneId = ZoneId.systemDefault(),
): WeatherState {
    val resources = context.resources
    val page = weather?.let { weatherPage(it, now, units, resources) }
    val outcome = status.outcome
    val content = when {
        page != null -> WeatherContent.Loaded(page)
        place == null && !hasLocation -> WeatherContent.NeedsLocation
        status.running.isNotEmpty() || outcome == null || outcome.succeeded -> WeatherContent.Loading
        else -> WeatherContent.Problem(outcome.problem)
    }
    val forecast = weather?.forecast?.takeIf { page != null }
    val updated = forecast?.let { resources.withTime(R.string.weather_updated, clockTime(it.fetchedAt, it.zone, now.atZone(it.zone), resources)) }
    // All times of the page are those of the place. Where the clocks show something else than the phone, it has to say so.
    val local = forecast?.zone?.takeIf { it.rules.getOffset(now) != phone.rules.getOffset(now) }
        ?.let { resources.withTime(R.string.weather_local_time, clockTime(now, it, now.atZone(phone), resources)) }
    return WeatherState(
        place = place,
        title = when {
            place == null -> resources.getString(R.string.app_name)
            place.name.isEmpty() -> resources.getString(R.string.place_current)
            else -> place.name
        },
        subtitle = listOfNotNull(
            // The name already says it when nothing better is known.
            if (place?.isCurrentLocation == true && place.name.isNotEmpty()) resources.getString(R.string.weather_my_location) else null,
            local,
            updated,
            // The weather is still there, so one word next to its time is enough.
            when {
                updated == null || outcome == null || outcome.succeeded || status.running.isNotEmpty() -> null
                outcome == RefreshOutcome.NoConnection -> resources.getString(R.string.weather_offline)
                else -> resources.getString(R.string.weather_refresh_failed)
            },
        ).joinToString(" · ").ifEmpty { null },
        content = content,
        isUpdating = page != null && status.running.isNotEmpty() && RefreshTrigger.Pulled !in status.running,
        isPulled = page != null && RefreshTrigger.Pulled in status.running,
        hasFailed = outcome?.succeeded == false,
    )
}

@get:StringRes
private val RefreshOutcome.problem: Int
    get() = when (this) {
        RefreshOutcome.NoPlace -> R.string.problem_no_location
        RefreshOutcome.NoConnection -> R.string.problem_no_connection
        RefreshOutcome.Unreachable -> R.string.problem_unreachable
        RefreshOutcome.SourceError -> R.string.problem_source_error
        RefreshOutcome.Paused -> R.string.problem_paused
        // The other two are successes. They never get here.
        else -> R.string.problem_unreadable
    }
