package io.github.handsomevictor.weather.ui.globe

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageDecoder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.core.Connection
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.connection
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.core.isAppOpen
import io.github.handsomevictor.weather.core.minutes
import io.github.handsomevictor.weather.core.reconnections
import io.github.handsomevictor.weather.core.textLanguage
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.local.City
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.ForecastRepository
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.data.repo.found
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeDemand
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.ui.weather.weatherPage
import io.github.handsomevictor.weather.work.WidgetRefresher
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the user looks at. [time] is null for now.
 *
 * @param isClose the globe is zoomed in, so that more detail can be seen.
 * @param isMoving the finger is still on the slider.
 * @param instead the time of the picture that is there while the one for now cannot come.
 */
internal data class GlobeLook(
    val layer: GlobeLayer, val time: Instant?, val isPlaying: Boolean = false, val isClose: Boolean = false, val isMoving: Boolean = false,
    val instead: Instant? = null,
) {
    fun indexIn(forecast: GlobeForecast, now: Instant) = forecast.layers.getValue(layer).indexAt(time ?: instead ?: now, layer)
}

@HiltViewModel
internal class GlobeViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val globe: GlobeRepository,
    private val weather: WeatherRepository,
    private val forecasts: ForecastRepository,
    private val clock: Clock,
    private val places: PlaceRepository,
    private val refresher: WidgetRefresher,
    settings: GlobeSettings,
    private val preferences: Settings,
    private val worldCities: Cities,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel(), GlobeActions {
    private val look = MutableStateFlow(GlobeLook(GlobeLayer.Temperature, time = null))
    private val problem = MutableStateFlow<FailureReason?>(null)
    private val loader = GlobeLoader(
        saved = globe.saved, load = globe::load, discard = { globe.discard(it) }, computation = Dispatchers.Default,
        onOutdated = ::lookForNewer,
    )
    private var outdated: Instant? = null

    /** The forecast that the user has asked for. Its pictures may be loaded, also when the page does nothing on its own. */
    private val asked = MutableStateFlow<Instant?>(null)
    private val update = MutableStateFlow(GlobeUpdate.Possible)
    private val updatesItself = settings.updatesItself
    private val mayLoad: Flow<Boolean> =
        combine(updatesItself, asked, globe.forecast) { itself, asked, forecast -> itself || asked != null && asked == forecast?.run }.distinctUntilChanged()

    /** The forecast that an older one was wanted for. Asked once, because the page can ask for many pictures. */
    private var given: Instant? = null

    private val savedPlaces: Flow<List<GlobePlace>> = places.all.flatMapLatest { all ->
        if (all.isEmpty()) return@flatMapLatest flowOf(emptyList())
        combine(all.map { place -> weather.weather(place.point).map { place to it } }) { found ->
            found.map { (place, weather) -> globePlace(place, weather, clock.instant()) }
        }
    }

    /** Null until the database has answered, which takes a few milliseconds. */
    val state: StateFlow<GlobeState?> = combine(
        globe.forecast, problem, savedPlaces, clock.minutes(), combine(updatesItself, update) { itself, update -> update.takeIf { !itself } }, ::GlobeState,
    )
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MILLIS), null)

    /** The pictures need much memory. They are gone some seconds after the page was left, and come back from the phone in a moment. */
    val pictures: StateFlow<LoadedPictures> = channelFlow {
        launch { context.reconnections().collect { if (updatesItself.first()) look() else if (mayLoad.first()) loader.retry() } }
        launch { loader.run(demands()) }
        launch {
            combine(demands(), loader.pictures) { demand, pictures ->
                val frame = demand?.run { forecast.layers.getValue(layer).frames[index] }
                frame?.takeIf { pictures.failed[it.file].let { reason -> reason != null && reason != FailureReason.NoConnection } }
            }.distinctUntilChanged().filterNotNull().collect(::goBack)
        }
        val detailed = MutableStateFlow<DetailedPicture?>(null)
        launch { loadDetails(detailed) }
        combine(loader.pictures, detailed, context.connection(), mayLoad) { pictures, detail, connection, mayLoad ->
            pictures.copy(detailed = detail, isOffline = connection == Connection.None, mayLoad = mayLoad)
        }.collect { send(it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MILLIS, replayExpirationMillis = 0), LoadedPictures())

    /**
     * Only for the picture on the screen, only when the globe is zoomed in, and only when it stays there for a moment. When there is nothing
     * better, nothing happens. Making one needs about 80 MB for a moment, which is too much for the smallest phones.
     */
    private suspend fun loadDetails(detailed: MutableStateFlow<DetailedPicture?>) {
        if (context.getSystemService(ActivityManager::class.java).isLowRamDevice) return
        combine(demands(), look, context.connection()) { demand, look, connection ->
            demand?.takeIf { look.isClose && !look.isPlaying && !look.isMoving }?.run {
                forecast.layers.getValue(layer).frames[index] to (mayLoad && connection != Connection.None)
            }
        }.distinctUntilChanged().collectLatest { wanted ->
            val (frame, mayLoad) = wanted ?: return@collectLatest
            if (detailed.value?.file == frame.file) return@collectLatest
            delay(REST_MILLIS)
            // The usual picture is needed more, and is there sooner.
            loader.pictures.first { frame.file in it.opened }
            val file = globe.loadDetailed(frame, mayLoad) ?: return@collectLatest
            try {
                detailed.value = DetailedPicture(frame.file, withContext(Dispatchers.Default) { DetailedPicture.decode(file) })
            } catch (_: IOException) {
                globe.discard(file.name)
            }
        }
    }

    /** The most famous cities of the world. Empty until they are read. */
    val cities: StateFlow<List<GlobeCity>> = flow { emit(globeCities(worldCities.all())) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Null until they are read, which takes a few milliseconds. */
    val lines: StateFlow<GlobeLines?> = combine(
        flow { emit(decodeLines("coast")) },
        settings.showsBorders.map { if (it) decodeLines("borders") else null },
        ::GlobeLines,
    ).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Lazily, null)

    /**
     * What the user wants about all pictures.
     *
     * @param isAsked by the button. Until all are there, or until the user stops it.
     * @param stopped the forecast that the user does not want all pictures of, although the settings say so.
     * @param attempt grows when something has to be asked again.
     */
    private data class Order(val isAsked: Boolean = false, val stopped: Instant? = null, val attempt: Int = 0)

    private data class Wish(val forecast: GlobeForecast, val attempt: Int, val isConnected: Boolean)

    private val order = MutableStateFlow(Order())
    private val wish: Flow<Wish?> = combine(
        globe.forecast, order, combine(settings.loadsAll, mayLoad) { all, may -> all && may }, context.connection(), context.isAppOpen(),
    ) { forecast, order, isAutomatic, connection, isOpen ->
        val isWanted = order.isAsked || isAutomatic && order.stopped != forecast?.run
        forecast?.takeIf { isWanted && isOpen }?.let { Wish(it, order.attempt, connection != Connection.None) }
    }.distinctUntilChanged()
    private val isDownloading = MutableStateFlow(false)
    private val downloadProblem = MutableStateFlow<FailureReason?>(null)

    /** Goes on when the user visits another page of the app, but not when the app is left. */
    init {
        viewModelScope.launch(Dispatchers.Default) {
            wish.collectLatest { wish ->
                if (wish == null || !wish.isConnected) return@collectLatest
                downloadProblem.value = null
                val missing = wish.forecast.missing(globe.saved.first(), look.value.layer, clock.instant())
                try {
                    isDownloading.value = missing.isNotEmpty()
                    val problem = downloadAll(missing) { globe.load(it) }
                    downloadProblem.value = problem
                    // Then it goes on when the network is back.
                    if (problem == FailureReason.NoConnection) return@collectLatest
                } finally {
                    isDownloading.value = false
                }
                order.update { it.copy(isAsked = false) }
            }
        }
    }

    /** Null without a forecast. */
    val download: StateFlow<GlobeDownload?> = combine(
        globe.forecast, globe.saved, wish, combine(isDownloading, downloadProblem, ::Pair), context.connection(),
    ) { forecast, saved, wish, (isRunning, problem), connection ->
        forecast?.let { globeDownload(it, saved, isRunning, isWanted = wish != null, isOffline = connection == Connection.None, problem) }
    }.distinctUntilChanged().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MILLIS), null)

    override fun downloadAll() {
        order.update { Order(isAsked = true, attempt = it.attempt + 1) }
        // Now its pictures may be loaded, also when the page does nothing on its own.
        viewModelScope.launch { asked.value = globe.forecast.first()?.run }
    }

    override fun stopDownload() {
        viewModelScope.launch {
            val run = globe.forecast.first()?.run
            order.update { it.copy(isAsked = false, stopped = run) }
        }
    }

    override fun onLook(new: GlobeLook) {
        look.value = new
    }

    /** What the page does on its own when it appears. */
    fun refresh() {
        viewModelScope.launch {
            // Not while the user waits for the answer.
            update.compareAndSet(GlobeUpdate.Newest, GlobeUpdate.Possible)
            if (updatesItself.first()) look(isPatient = true)
        }
    }

    /** Looks for a new forecast. Old pictures stay until there are new ones. */
    private suspend fun look(isUrgent: Boolean = false, isPatient: Boolean = false): RefreshResult {
        val result = globe.refresh(isUrgent, isPatient, ::frameOnScreen)
        problem.value = (result as? RefreshResult.Failed)?.reason
        if (problem.value == null) loader.retry()
        return result
    }

    /** The source has deleted a picture, so there must be a newer forecast. When there is none, it does not help to ask again. */
    private suspend fun lookForNewer() {
        val run = globe.forecast.first()?.run
        if (run == outdated) return
        outdated = run
        viewModelScope.launch {
            look(isUrgent = true)
            stayAsked()
        }
    }

    /** Nobody has the picture on the screen. Then an older forecast is better than no colours. */
    private suspend fun goBack(missing: GlobeFrame) {
        val run = globe.forecast.first()?.run
        if (run == given) return
        given = run
        if (globe.goBack(missing, ::frameOnScreen)) {
            stayAsked()
            loader.retry()
        }
    }

    /** The forecast is another one now, but the user has asked for it. */
    private suspend fun stayAsked() {
        if (asked.value != null) asked.value = globe.forecast.first()?.run
    }

    override fun retry() {
        problem.value = null
        given = null
        loader.retry()
        viewModelScope.launch {
            if (updatesItself.first()) {
                look()
                return@launch
            }
            if (update.value == GlobeUpdate.Running) return@launch
            update.value = GlobeUpdate.Running
            var result: RefreshResult? = null
            try {
                result = look(isUrgent = true)
                asked.value = globe.forecast.first()?.run
            } finally {
                update.value = if (result == RefreshResult.StillFresh) GlobeUpdate.Newest else GlobeUpdate.Possible
            }
        }
    }

    private fun frameOnScreen(forecast: GlobeForecast): GlobeFrame =
        look.value.copy(instead = null).let { forecast.layers.getValue(it.layer).frames[it.indexIn(forecast, clock.instant())] }

    private fun demands(): Flow<GlobeDemand?> =
        combine(globe.forecast, look, context.connection(), clock.minutes(), mayLoad) { forecast, look, connection, now, mayLoad ->
            val isMetered = connection != Connection.Unmetered
            forecast?.let { GlobeDemand(it, look.layer, look.indexIn(it, now), look.isPlaying, isMetered, look.isMoving, mayLoad) }
        }.distinctUntilChanged()

    private fun decodeLines(name: String) = GlobePicture.decode(
        ImageDecoder.createSource(context.assets, "globe/$name.png"), GlobePicture.LINES_WIDTH, GlobePicture.LINES_HEIGHT,
    )

    // The sheet

    /** @param saved the marker that was tapped. @param city of the world that was tapped. Both are null for any other point. */
    private class Tap(val point: GeoPoint, val saved: GlobePlace?, val city: City?) {
        val grid = GridPoint.of(point.latitude, point.longitude)
    }

    /** @param name what the point is called in the language of the app. It takes a moment to find that out. */
    private data class Chosen(
        val tap: Tap, val name: Deferred<PlaceName?>, val problem: FailureReason? = null, val saving: Saving = Saving.Possible,
    )

    private val chosen = MutableStateFlow<Chosen?>(null)
    private val languages = MutableStateFlow(context.resources.configuration.locales[0])
    private var asking: Job? = null

    /** Null when nothing is chosen. */
    val point: StateFlow<GlobePointState?> = chosen.map { it?.tap }.distinctUntilChanged()
        .flatMapLatest { tap -> if (tap == null) flowOf(null) else describe(tap) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MILLIS), null)

    override fun choose(target: GlobeTarget) {
        val tap = Tap(target.point, target.saved, target.city?.city)
        chosen.value = Chosen(tap, nameOf(tap))
        askForWeather()
    }

    /** The phone often knows only the district in the middle of a city. So a city keeps the name that it has on the globe. */
    private fun nameOf(tap: Tap): Deferred<PlaceName?> = scope.async {
        when {
            tap.saved != null -> null
            tap.city != null -> tap.city.found(languages.value).run { PlaceName(name, region, country, countryCode) }
            else -> places.nameOf(tap.grid)
        }
    }

    /** One request for one tap. The measurements of the stations nearby would be more, and the forecast knows the weather now, too. */
    override fun askForWeather() {
        val tap = chosen.value?.tap ?: return
        change(tap) { it.copy(problem = null) }
        asking?.cancel()
        asking = viewModelScope.launch {
            val result = forecasts.refresh(tap.grid, ForecastDetail.Full)
            change(tap) { it.copy(problem = (result as? RefreshResult.Failed)?.reason) }
        }
    }

    /**
     * Saves the place under the name that the sheet shows. A phone without a service for names calls it by its position. Goes on when
     * the sheet or the app is closed.
     */
    override fun add() {
        val now = chosen.value?.takeIf { it.saving == Saving.Possible } ?: return
        val tap = now.tap
        change(tap) { it.copy(saving = Saving.Running) }
        scope.launch {
            val name = now.name.await()
            val found = FoundPlace(
                name = name?.name ?: GlobeTexts(context.inAppLanguage().resources).coordinates(tap.point, digits = 2),
                region = name?.region,
                country = name?.country,
                countryCode = name?.countryCode,
                timezone = forecasts.timezone(tap.grid),
                point = tap.grid,
                // The names of the phone are not always in the language of the app. The next line looks for a better one.
                language = if (name?.isNearby == true) name.savedLanguage(context.textLanguage()) else "",
                exact = tap.point,
                geonamesId = tap.city?.geonamesId,
            )
            val result = places.add(found)
            places.translateNames()
            if (result != AddResult.TooMany) places.all.first { all -> all.any { it.isAt(tap.grid) } }
            change(tap) { it.copy(saving = if (result == AddResult.TooMany) Saving.TooMany else Saving.Possible) }
            // The widgets show the first place when the phone was never found.
            refresher.redraw()
        }
    }

    private fun Place.isAt(point: GridPoint) = !isCurrentLocation && this.point == point

    /** Nothing happens when the user has chosen another place in the meantime. */
    private fun change(tap: Tap, new: (Chosen) -> Chosen) = chosen.update { if (it?.tap === tap) new(it) else it }

    override fun close() {
        asking?.cancel()
        chosen.value = null
    }

    /** The names of places change with the language, too. */
    fun onLanguage(locale: Locale) {
        if (locale == languages.value) return
        languages.value = locale
        scope.launch { if (places.translateNames()) refresher.redraw() }
        val tap = chosen.value?.tap ?: return
        val name = nameOf(tap)
        change(tap) { it.copy(name = name) }
    }

    private fun describe(tap: Tap): Flow<GlobePointState> {
        val name = if (tap.saved == null) nameOfPoint(tap) else nameOfPlace(tap, tap.saved)
        val saving = combine(chosen, places.all) { chosen, all ->
            if (tap.saved != null || all.any { it.isAt(tap.grid) }) Saving.Saved else chosen?.saving
        }
        val reading = combine(preferences.units, languages) { units, _ -> units }
        val page = combine(weather.weather(tap.grid), clock.minutes(), reading) { data, now, units ->
            data?.let { weatherPage(it, now, units, context.inAppLanguage().resources) }
        }
        return combine(name, page, chosen, saving) { found, weather, chosen, state ->
            GlobePointState(tap.point, found, weather, chosen?.problem, state)
        }.distinctUntilChanged()
    }

    private fun nameOfPoint(tap: Tap): Flow<PointName> =
        chosen.mapNotNull { now -> now?.takeIf { it.tap === tap }?.name }.distinctUntilChanged().transformLatest { name ->
            emit(PointName.Searching)
            emit(name.await()?.let { PointName.Known(it.name, it.country) } ?: PointName.Unknown)
        }

    private fun nameOfPlace(tap: Tap, saved: GlobePlace): Flow<PointName> = places.all.map { all ->
        val name = all.firstOrNull { it.isCurrentLocation == saved.isCurrentLocation && it.point == tap.grid }?.name ?: saved.name
        if (name.isEmpty()) PointName.CurrentLocation else PointName.Known(name, country = null)
    }

    private companion object {
        const val KEEP_MILLIS = 5_000L
        const val REST_MILLIS = 300L
    }
}
