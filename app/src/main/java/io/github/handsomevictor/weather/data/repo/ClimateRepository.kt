package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.data.local.ClimateDao
import io.github.handsomevictor.weather.data.local.ClimateStatsRow
import io.github.handsomevictor.weather.data.local.HistoryStopRow
import io.github.handsomevictor.weather.data.local.HistoryYearRow
import io.github.handsomevictor.weather.data.local.toRow
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.openmeteo.historyUrl
import io.github.handsomevictor.weather.data.remote.openmeteo.parseHistory
import io.github.handsomevictor.weather.data.remote.openmeteo.recentDaysUrl
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.CLIMATE_YEARS
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.domain.climate.MONTHS
import io.github.handsomevictor.weather.domain.climate.MonthClimate
import io.github.handsomevictor.weather.domain.climate.PlaceClimate
import io.github.handsomevictor.weather.domain.climate.UnfinishedYear
import io.github.handsomevictor.weather.domain.climate.lastFullYear
import io.github.handsomevictor.weather.domain.climate.monthClimate
import io.github.handsomevictor.weather.domain.climate.neededYears
import io.github.handsomevictor.weather.domain.climate.today
import io.github.handsomevictor.weather.domain.climate.yearClimate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.Clock
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

/** What happens to the full years that are missing at one place. [done] of [CLIMATE_YEARS] are there. */
sealed interface HistoryDownload {
    val done: Int

    /** Another place comes first. */
    data class Waiting(override val done: Int) : HistoryDownload

    data class Running(val year: Int, override val done: Int) : HistoryDownload

    /** By the user, and only the user goes on. The years that are there stay. */
    data class Stopped(override val done: Int) : HistoryDownload

    data class Failed(val reason: FailureReason, override val done: Int) : HistoryDownload
}

/**
 * The weather of the past years, for the climate pages. One request brings one year of one place. A year that
 * is there is never requested again, and a year that is only half there is not shown as if it were complete.
 */
class ClimateRepository(
    private val dao: ClimateDao,
    private val http: LimitedHttp,
    /** For the source, a year counts as 26 requests. So the years have their own, lower limit on top. */
    private val yearLimiter: RequestLimiter,
    private val archiveUrl: HttpUrl,
    private val forecastUrl: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    /** Downloads go on when the page is closed. */
    private val scope: CoroutineScope,
    private val calculating: CoroutineDispatcher,
) {
    private val onePlaceAtATime = Mutex()

    /** The stops are saved in the order in which the user has asked for them. */
    private val stops = Mutex()
    private val jobs = HashMap<String, Job>()
    private val states = MutableStateFlow<Map<String, HistoryDownload>>(emptyMap())

    /** By [GridPoint.id]. A place without missing years is not in here. */
    val downloads: StateFlow<Map<String, HistoryDownload>> = states.asStateFlow()

    /** Calculating takes a moment, and a page asks again whenever it is opened. */
    private val calculated = ConcurrentHashMap<String, Calculated>()

    private class Calculated(val from: List<HistoryYearRow>, val climate: PlaceClimate?)

    /** Null until [CLIMATE_YEARS] full years are saved. Works without a connection. */
    fun climate(point: GridPoint): Flow<PlaceClimate?> = dao.observeYears(point.id)
        .distinctUntilChanged()
        .map { years ->
            calculated[point.id]?.takeIf { it.from == years } ?: Calculated(years, calculate(point.id, years)).also {
                if (calculated.size >= MOST_CALCULATED) calculated.clear()
                calculated[point.id] = it
            }
        }
        .map { it.climate }
        .flowOn(calculating)

    /** Requests what is missing. Nothing when everything is there, or when the user has cancelled the download. */
    fun load(place: Place) {
        val gridId = place.point.id
        synchronized(jobs) {
            if (jobs[gridId]?.isActive == true) return
            jobs[gridId] = scope.launch { if (loadFullYears(place)) refreshing { loadUnfinishedYear(place) } }
        }
    }

    /** What is there stays there. [load] does nothing for this place until [forgetStop], also after a restart of the app. */
    fun stop(point: GridPoint) {
        synchronized(jobs) {
            jobs.remove(point.id)?.cancel()
            states.update { it + (point.id to HistoryDownload.Stopped(it[point.id]?.done ?: 0)) }
        }
        // Started at once, so that it is in the queue before anything that the user does next.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { stops.withLock { dao.putStop(HistoryStopRow(point.id)) } }
    }

    /** The user wants the history of this place after all. The next [load] goes on with it. */
    suspend fun forgetStop(point: GridPoint) {
        stops.withLock { dao.deleteStop(point.id) }
        states.update { if (it[point.id] is HistoryDownload.Stopped) it - point.id else it }
    }

    private suspend fun isStopped(point: GridPoint) = stops.withLock { dao.countStops(point.id) } > 0

    /** What [load] is going to say about a place whose history is not complete, for the moment until it does. */
    suspend fun expected(place: Place): HistoryDownload {
        val missing = missingYears(place)
        val done = CLIMATE_YEARS - missing.size
        if (isStopped(place.point)) return HistoryDownload.Stopped(done)
        return HistoryDownload.Running(missing.firstOrNull() ?: lastFullYear(place.today(clock.instant())), done)
    }

    /** In the order in which they are loaded. */
    private suspend fun missingYears(place: Place): List<Int> {
        val saved = dao.years(place.point.id).filter { it.isFull }.map { it.year }
        return neededYears(place.today(clock.instant())) - saved.toSet()
    }

    /** The same date one year ago. Null when it is not saved. One year before a February 29 is a February 28. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun thisDayLastYear(place: Place): Flow<DayClimate?> = clock.minutes()
        .map { place.today(it).minusYears(1) }
        .distinctUntilChanged()
        .flatMapLatest { dao.observeDay(place.point.id, it.toEpochDay()) }
        .map { it?.toDay() }
        .distinctUntilChanged()

    /** Two weeks at once, because they count as one request. So this is needed only every two weeks. */
    suspend fun loadThisDayLastYear(place: Place): RefreshResult = refreshing {
        val date = place.today(clock.instant()).minusYears(1)
        if (dao.countDay(place.point.id, date.toEpochDay()) > 0) return@refreshing RefreshResult.StillFresh
        val days = parse(http.get(historyUrl(archiveUrl, place.point, date, date.plusDays(13))).text).days
        if (days.none { it.date == date }) return@refreshing RefreshResult.Failed(FailureReason.UnreadableAnswer)
        dao.putDays(days.map { it.toRow(place.point.id) })
        RefreshResult.Updated
    }

    /** Returns false when it did not work. */
    private suspend fun loadFullYears(place: Place): Boolean {
        val gridId = place.point.id
        val missing = missingYears(place)
        if (missing.isEmpty()) {
            report(gridId, null)
            return true
        }
        var done = CLIMATE_YEARS - missing.size
        if (isStopped(place.point)) {
            report(gridId, HistoryDownload.Stopped(done))
            return false
        }
        val hasFailedBefore = states.value[gridId] is HistoryDownload.Failed
        return afterTheOthers(whenItWaits = { if (!hasFailedBefore) report(gridId, HistoryDownload.Waiting(done)) }) {
            for (year in missing) {
                val running = HistoryDownload.Running(year, done)
                val result = coroutineScope {
                    val showing = launch(start = CoroutineStart.UNDISPATCHED) {
                        // A second try without a connection fails at once. The page would only flicker.
                        if (hasFailedBefore && year == missing.first()) delay(SHOW_AFTER)
                        report(gridId, running)
                    }
                    refreshing { loadYear(place, year, lastDayOf(year)) }.also { showing.cancelAndJoin() }
                }
                if (result is RefreshResult.Failed) {
                    report(gridId, HistoryDownload.Failed(result.reason, done))
                    return@afterTheOthers false
                }
                done++
            }
            report(gridId, null)
            true
        }
    }

    /** One place at a time. The page speaks of another place, so [whenItWaits] is only for the case that there is one. */
    private suspend fun <T> afterTheOthers(whenItWaits: suspend () -> Unit, load: suspend () -> T): T {
        if (!onePlaceAtATime.tryLock()) {
            whenItWaits()
            onePlaceAtATime.lock()
        }
        return try {
            load()
        } finally {
            onePlaceAtATime.unlock()
        }
    }

    /** The days of this year so far. They do not count for the statistics yet, so a few missing days do not matter. */
    private suspend fun loadUnfinishedYear(place: Place): RefreshResult {
        // The answer for a full year may have brought the time zone.
        val current = dao.places().find { it.gridId == place.point.id }?.toPlace() ?: place
        val today = current.today(clock.instant())
        val year = lastFullYear(today) + 1
        // The last hours of yesterday may not be there yet, and then its maximum would be wrong for ever.
        val until = minOf(today.minusDays(2), lastDayOf(year))
        val saved = dao.years(place.point.id).find { it.year == year }
        val isOld = saved == null || until.toEpochDay() - saved.lastDay >= UPDATE_AFTER_DAYS
        return if (until.year == year && isOld) loadYear(current, year, until) else RefreshResult.StillFresh
    }

    /** Adds the days that are missing in one year, up to [until]. */
    private suspend fun loadYear(place: Place, year: Int, until: LocalDate): RefreshResult {
        val gridId = place.point.id
        val saved = dao.years(gridId).find { it.year == year }?.let { LocalDate.ofEpochDay(it.lastDay) }
        val from = saved?.plusDays(1) ?: LocalDate.of(year, Month.JANUARY, 1)
        val url = historyUrl(archiveUrl, place.point, from, until)
        val archive = parse(yearLimiter.run { http.get(url) }.text)
        archive.timezone?.let { dao.setTimezone(gridId, it) }
        val days = fillLastDays(archive.days.filter { it.date in from..until }, place, from, until)
        val last = days.lastOrNull { it.isUsable }?.date ?: return RefreshResult.Failed(FailureReason.UnreadableAnswer)
        // These days are never requested again, so they must be right.
        val usable = days.count { it.isUsable }.toDouble() / (ChronoUnit.DAYS.between(from, last) + 1)
        val isCutOff = until == lastDayOf(year) && last != until
        if (usable < SMALLEST_PART || isCutOff) return RefreshResult.Failed(FailureReason.UnreadableAnswer)
        dao.addToYear(days.filter { it.date <= last }.map { it.toRow(gridId) }, HistoryYearRow(gridId, year, last.toEpochDay()))
        return RefreshResult.Updated
    }

    /** The archive can be a few days behind. Then the forecast source knows them already. */
    private suspend fun fillLastDays(days: List<DayClimate>, place: Place, from: LocalDate, until: LocalDate): List<DayClimate> {
        val today = place.today(clock.instant())
        val archive = days.associateBy { it.date }
        val lastDays = (LAST_DAYS downTo 1L).map { today.minusDays(it) }.filter { it in from..until }
        val firstGap = lastDays.firstOrNull { archive[it]?.isComplete != true } ?: return days
        val back = ChronoUnit.DAYS.between(firstGap, today).toInt()
        val recent = parse(http.get(recentDaysUrl(forecastUrl, place.point, back)).text).days.filter { it.date in firstGap..until }
        val filled = recent.associate { it.date to (archive[it.date]?.orElse(it) ?: it) }
        return (archive + filled).values.sortedBy { it.date }
    }

    private suspend fun parse(text: String) = withContext(calculating) { parseHistory(json, text) }

    private suspend fun calculate(gridId: String, saved: List<HistoryYearRow>): PlaceClimate? {
        val years = saved.filter { it.isFull }.map { it.year }.takeLast(CLIMATE_YEARS)
        if (years.size < CLIMATE_YEARS) return null
        val unfinished = saved.lastOrNull { it.year > years.last() }
        val end = unfinished?.lastDay ?: lastDayOf(years.last()).toEpochDay()
        val days = dao.days(gridId, LocalDate.of(years.first(), Month.JANUARY, 1).toEpochDay(), end).map { it.toDay() }
        val counted = days.filter { it.date.year in years }
        val months = statistics(gridId, years, counted)
        return PlaceClimate(
            years = years,
            months = months,
            year = yearClimate(counted, months),
            days = days.groupBy { YearMonth.from(it.date) },
            unfinished = unfinished?.let { UnfinishedYear(it.year, LocalDate.ofEpochDay(it.lastDay)) },
        )
    }

    /** From the cache, or calculated and saved there. */
    private suspend fun statistics(gridId: String, years: List<Int>, days: List<DayClimate>): List<MonthClimate> {
        val key = years.joinToString(",")
        val saved = try {
            dao.stats(gridId, years.size).filter { it.years == key }.map { json.decodeFromString<MonthClimate>(it.json) }
        } catch (_: SerializationException) {
            emptyList()
        }
        if (saved.size == MONTHS) return saved
        return Month.entries.map { monthClimate(it, days) }.also { months ->
            dao.putStats(months.map { ClimateStatsRow(gridId, it.month, years.size, key, json.encodeToString(it)) })
        }
    }

    /** A download that was stopped says nothing any more. */
    private suspend fun report(gridId: String, state: HistoryDownload?) {
        val context = currentCoroutineContext()
        synchronized(jobs) {
            if (context.isActive) states.update { if (state == null) it - gridId else it + (gridId to state) }
        }
    }

    private fun lastDayOf(year: Int): LocalDate = LocalDate.of(year, Month.DECEMBER, 31)

    private companion object {
        val SHOW_AFTER = 400.milliseconds
        const val UPDATE_AFTER_DAYS = 7
        const val LAST_DAYS = 10L
        const val SMALLEST_PART = 0.9
        const val MOST_CALCULATED = 6
    }
}

/** The day says something about the climate. */
private val DayClimate.isUsable: Boolean get() = maxTemperature != null && minTemperature != null && precipitation != null

/** Snow depth is not in here: the sea and glaciers have none. */
private val DayClimate.isComplete: Boolean
    get() = isUsable && meanTemperature != null && snowfall != null && windGusts != null && sunshine != null && daylight != null

private fun DayClimate.orElse(other: DayClimate) = DayClimate(
    date = date,
    maxTemperature = maxTemperature ?: other.maxTemperature,
    minTemperature = minTemperature ?: other.minTemperature,
    meanTemperature = meanTemperature ?: other.meanTemperature,
    precipitation = precipitation ?: other.precipitation,
    snowfall = snowfall ?: other.snowfall,
    snowDepth = snowDepth ?: other.snowDepth,
    windGusts = windGusts ?: other.windGusts,
    sunshine = sunshine ?: other.sunshine,
    daylight = daylight ?: other.daylight,
)
