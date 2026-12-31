package io.github.handsomevictor.weather.ui.climate

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.core.reconnections
import io.github.handsomevictor.weather.core.textLanguage
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateRepository
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.HistoryDownload
import io.github.handsomevictor.weather.data.repo.MOST_CLIMATE_PLACES
import io.github.handsomevictor.weather.data.repo.ShownPlace
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.CLIMATE_YEARS
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import io.github.handsomevictor.weather.domain.climate.today
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import java.util.Locale
import javax.inject.Inject

/** The whole climate page, except for the choice of the month. */
@Immutable
data class ClimateState(
    val places: List<PlaceChip>,
    val canAdd: Boolean,
    /** The places whose history is not there yet. */
    val downloads: List<DownloadState>,
    /** The places whose history is there. Null when there is none. */
    val pages: ClimatePages?,
    /** The next month at the first place, from 1 to 12. */
    val nextMonth: Int,
)

@Immutable
data class PlaceChip(val place: Place, val key: PlaceKey)

/** @param done so many years are there. @param isMoving a year is on its way. */
@Immutable
data class DownloadState(
    val place: Place,
    val name: String,
    /** "Downloading the data of 2024, 2/3", or why it has stopped. */
    val text: String,
    val action: DownloadAction,
    val done: Int,
    val isMoving: Boolean,
)

enum class DownloadAction(val label: Int) {
    Cancel(R.string.climate_cancel),
    Continue(R.string.climate_continue),
    Retry(R.string.problem_retry),
}

/** @param visit another number when another page has asked for a place. Then the page starts at its top again. */
@Immutable
data class ClimateView(
    /** Null as long as the user has not chosen one. */
    val month: Int? = null,
    /** The whole year comes first, until the user chooses a month. */
    val isYear: Boolean = month == null,
    /** The way back goes to the whole year. */
    val cameFromYear: Boolean = false,
    val visit: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ClimateViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val saved: SavedStateHandle,
    private val places: ClimatePlaces,
    private val climates: ClimateRepository,
    private val settings: Settings,
    private val clock: Clock,
) : ViewModel() {
    private val languages = MutableStateFlow(context.resources.configuration.locales[0])

    /** What the page has shown last. Between the end of a download and its first numbers, it stays. */
    private var shownDownloads = emptyMap<String, HistoryDownload>()

    /** The lines are drawn once, when the chart appears for the first time. */
    var chartWasShown = false

    private val views = MutableStateFlow(
        ClimateView(saved[MONTH], saved[IS_YEAR] ?: true, saved[CAME_FROM_YEAR] ?: false, saved[VISIT] ?: 0),
    )
    val view: StateFlow<ClimateView> = views.asStateFlow()

    /** Null until the database has answered. Loads what is missing as long as the page is on the screen. */
    val state: StateFlow<ClimateState?> = flow { emitAll(states(tried = mutableSetOf())) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // Another page has asked for the climate of a place.
        viewModelScope.launch { places.opened.collect { show(ClimateView(visit = views.value.visit + 1)) } }
    }

    fun showMonth(month: Int) = show(views.value.run { ClimateView(month, cameFromYear = isYear, visit = visit) })

    fun showYear() = show(views.value.run { ClimateView(month, isYear = true, visit = visit) })

    fun remove(place: Place) {
        viewModelScope.launch { places.remove(place.point) }
    }

    fun cancel(place: Place) = climates.stop(place.point)

    /** The user wants to go on, or to try it again. */
    fun load(place: Place) {
        viewModelScope.launch {
            climates.forgetStop(place.point)
            climates.load(place)
        }
    }

    fun onLanguage(locale: Locale) {
        languages.value = locale
        viewModelScope.launch { places.translateNames(context.textLanguage()) }
    }

    private fun show(view: ClimateView) {
        views.value = view
        saved[MONTH] = view.month
        saved[IS_YEAR] = view.isYear
        saved[CAME_FROM_YEAR] = view.cameFromYear
        saved[VISIT] = view.visit
    }

    private fun states(tried: MutableSet<GridPoint>): Flow<ClimateState> = places.shown.flatMapLatest { shown ->
        // The texts of all months take longer than the progress of a download.
        val prepared = combine(climatesOf(shown), settings.units, languages) { ready, units, _ ->
            val expected = shown.filterIndexed { index, _ -> ready[index] == null }
                .associate { (place) -> place.point.id to climates.expected(place) }
            Prepared(shown, ready, expected, units, context.inAppLanguage().resources)
        }
        // What is saved does not wait for the requests.
        val loading = flow<ClimateState> {
            load(shown, tried)
            context.reconnections().collect { retry(shown) }
        }
        merge(combine(prepared, climates.downloads) { page, running -> page.with(running) }, loading)
    }

    /** @param tried when another place comes, one that did not work is not requested again. Only the user or the network does that. */
    private suspend fun load(shown: List<ShownPlace>, tried: MutableSet<GridPoint>) {
        tried.retainAll(shown.map { it.place.point }.toSet())
        for ((place) in shown) {
            places.look(place)
            if (tried.add(place.point)) climates.load(place)
        }
    }

    private fun retry(shown: List<ShownPlace>) {
        for ((place) in shown) if (climates.downloads.value[place.point.id] is HistoryDownload.Failed) climates.load(place)
    }

    private fun climatesOf(shown: List<ShownPlace>): Flow<List<PlaceClimate?>> =
        if (shown.isEmpty()) flowOf(emptyList()) else combine(shown.map { climates.climate(it.place.point) }) { it.toList() }

    private fun Prepared.with(running: Map<String, HistoryDownload>): ClimateState {
        val now = clock.instant()
        shownDownloads = missing.associate { chip ->
            val id = chip.place.point.id
            // The last one is there until the download says something.
            id to (running[id] ?: shownDownloads[id] ?: expected.getValue(id))
        }
        val today = chips.firstOrNull()?.place?.today(now) ?: now.atZone(clock.zone).toLocalDate()
        return ClimateState(
            places = chips,
            canAdd = chips.size in 1..<MOST_CLIMATE_PLACES,
            downloads = missing.map { downloadState(it, shownDownloads.getValue(it.place.point.id), resources) },
            pages = pages,
            nextMonth = today.plusMonths(1).monthValue,
        )
    }

    /** Everything that does not depend on a running download, in one language. */
    private class Prepared(
        shown: List<ShownPlace>,
        ready: List<PlaceClimate?>,
        /** For the places without a history, by their grid point. */
        val expected: Map<String, HistoryDownload>,
        units: Units,
        val resources: Resources,
    ) {
        val chips = shown.chips(resources)
        val missing = chips.filterIndexed { index, _ -> ready[index] == null }
        val pages = chips.zip(ready) { chip, climate -> climate?.let { chip.key to it } }.filterNotNull()
            .takeIf { it.isNotEmpty() }?.let { climatePages(it, units, resources) }
    }

    private companion object {
        const val MONTH = "month"
        const val IS_YEAR = "isYear"
        const val CAME_FROM_YEAR = "cameFromYear"
        const val VISIT = "visit"
    }
}

/** The names of the places. Without a comparison, no place needs a colour. */
internal fun List<ShownPlace>.chips(resources: Resources): List<PlaceChip> = map { (place, slot) ->
    PlaceChip(place, PlaceKey(place.name.ifEmpty { resources.getString(R.string.place_current) }, slot.takeIf { size > 1 }))
}

internal fun downloadState(chip: PlaceChip, download: HistoryDownload, resources: Resources): DownloadState {
    val (text, action) = when (download) {
        is HistoryDownload.Waiting -> resources.getString(R.string.climate_waiting) to DownloadAction.Cancel
        is HistoryDownload.Running ->
            resources.getString(R.string.climate_downloading, download.year, download.done + 1, CLIMATE_YEARS) to DownloadAction.Cancel
        is HistoryDownload.Stopped -> resources.getString(R.string.climate_stopped, download.done, CLIMATE_YEARS) to DownloadAction.Continue
        is HistoryDownload.Failed -> resources.getString(download.reason.problem) to DownloadAction.Retry
    }
    return DownloadState(chip.place, chip.key.name, text, action, download.done, isMoving = download is HistoryDownload.Running)
}

private val FailureReason.problem: Int
    get() = when (this) {
        FailureReason.NoConnection -> R.string.problem_no_connection
        FailureReason.Unreachable -> R.string.problem_unreachable
        FailureReason.SourceError -> R.string.problem_source_error
        FailureReason.Paused -> R.string.problem_paused
        FailureReason.UnreadableAnswer -> R.string.problem_unreadable
    }
