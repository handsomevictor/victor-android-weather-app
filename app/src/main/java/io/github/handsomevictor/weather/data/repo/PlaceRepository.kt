package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.local.RemovedPlace
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.hasOtherAlertsThan
import io.github.handsomevictor.weather.data.local.textOfCodes
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.location.LocationSource
import io.github.handsomevictor.weather.location.PlaceName
import io.github.handsomevictor.weather.location.PlaceNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Clock
import java.time.ZoneId
import java.util.Locale

/** What happened to a place that the user has chosen. */
sealed interface AddResult {
    /** @param id the [Place.id] of the new place. */
    data class Added(val id: Long) : AddResult
    data class AlreadyThere(val id: Long) : AddResult

    /** There are [PlaceRepository.MOST_PLACES] of them. */
    data object TooMany : AddResult
}

/** The places of the user: where the phone is, and the saved ones. */
class PlaceRepository(
    database: WeatherDatabase,
    private val finder: PlaceFinder,
    private val clock: Clock,
    private val location: LocationSource,
    private val names: PlaceNames,
    private val frenchZones: FrenchZones,
    /** The language of the app. */
    private val language: () -> Locale,
    /** "Near Paris", in the same language. */
    private val nearby: (String) -> String,
) {
    private val places = database.places()
    private val saved = database.savedPlaces()
    private val climate = database.climate()
    private val updating = Mutex()
    private val adding = Mutex()

    /** The current location first, then the others in the order of the user. */
    val all: Flow<List<Place>> = places.observeAll().map { rows -> rows.map { it.toPlace() } }

    /** To be called when a page with a search opens. */
    suspend fun prepareSearch() = finder.prepare()

    /** Finds places by their name, see [PlaceFinder.search]. Throws an IOException when there is no answer. */
    suspend fun search(text: String, locale: Locale): List<FoundPlace> = finder.search(text, locale)

    /** What can be found without a connection, see [PlaceFinder.known]. */
    suspend fun known(text: String, locale: Locale, before: List<FoundPlace> = emptyList()): List<FoundPlace> =
        finder.known(text, locale, before)

    /**
     * There is one place at a grid point, because its weather is the same. The only exception are two places in different French
     * departments, such as the two ends of a bridge over the Rhône: they have other alerts.
     */
    suspend fun add(found: FoundPlace): AddResult = adding.withLock {
        val rows = saved.all()
        val exactZones = found.exact?.let {
            textOfCodes(withContext(Dispatchers.Default) { frenchZones.at(it.latitude, it.longitude, found.countryCode) })
        }
        val same = rows.firstOrNull { row ->
            val isNumber = row.geonamesId != null && row.geonamesId == found.geonamesId
            isNumber || (row.gridId == found.point.id && !row.hasOtherAlertsThan(exactZones))
        }
        if (same != null) return@withLock AddResult.AlreadyThere(same.id)
        if (rows.size >= MOST_PLACES) return@withLock AddResult.TooMany
        val row = PlaceRow(
            isCurrentLocation = false,
            name = found.name,
            region = found.region,
            country = found.country,
            countryCode = found.countryCode,
            // Until the forecast says more.
            timezone = found.timezone ?: ZoneId.systemDefault().id,
            gridId = found.point.id,
            sortOrder = (rows.maxOfOrNull { it.sortOrder } ?: -1) + 1,
            updatedAt = clock.instant().epochSecond,
            language = found.language,
            geonamesId = found.geonamesId,
            exactZones = exactZones,
        )
        AddResult.Added(saved.insert(row))
    }

    /** Deletes a saved place and its weather. The result brings it back with [restore]. The current location cannot be deleted. */
    suspend fun remove(id: Long): RemovedPlace? {
        val removed = saved.remove(id) ?: return null
        forgetUnused(GridPoint.parse(removed.place.gridId))
        return removed
    }

    suspend fun restore(removed: RemovedPlace) = saved.restore(removed)

    /** @param to the position among the saved places, 0 is the first one. */
    suspend fun move(id: Long, to: Int) = saved.move(id, to)

    /**
     * Deletes everything that is saved for a grid point, unless a place is there. Every cache of grid points belongs in here.
     * Also to be called after something was saved for a place, because the user can have deleted it in the meantime.
     */
    suspend fun forgetUnused(point: GridPoint) {
        saved.forgetUnused(point.id)
        // The history also stays for the places whose climate the user has looked at.
        climate.deleteUnused()
    }

    suspend fun setTimezone(id: Long, timezone: String) = places.setTimezone(id, timezone)

    /**
     * The place of the widgets: where the phone is, or the first one that the user has saved. That one also when the app may not know any more
     * where the phone is, because the last position gets old. It only stays when there is nothing else.
     */
    suspend fun ofWidgets(): Place? = all.first().let { all -> all.firstOrNull { !it.isCurrentLocation || location.isAllowed() } ?: all.firstOrNull() }

    /**
     * Gives all places their names in the language of the app. A name that nobody knows now stays until this is called again.
     *
     * @return whether a name is new.
     */
    suspend fun translateNames(): Boolean {
        val locale = language()
        var isNew = false
        // First what the app knows itself, so that most names change at once.
        for (ask in listOf(false, true)) {
            for (row in places.inOtherLanguages(locale.language)) {
                val name = translated(row, locale, ask) ?: continue
                if (name.isNearby && (row.name == name.name || !row.canBeNearby())) continue
                // When the phone has moved in the meantime, this is the name of another place. The refresh that has moved it finds the new one.
                if (places.setName(row.id, row.gridId, name.name, name.region, name.country, name.savedLanguage(locale)) > 0) isNew = true
            }
        }
        return isNew
    }

    private suspend fun translated(row: PlaceRow, locale: Locale, ask: Boolean): PlaceName? {
        val point = GridPoint.parse(row.gridId)
        if (row.isCurrentLocation && ask) return nameOf(point, locale)
        val found = try {
            finder.translated(row.name, row.geonamesId, point, locale, ask)
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
        if (found != null) return PlaceName(found.name, found.region, found.country, found.countryCode)
        // A place from the globe has no number: its name came from the phone, too.
        return if (ask && row.geonamesId == null) nameOf(point, locale) else null
    }

    /** The exact name of a place is better than a town in the area, also when it is in another language. */
    private fun PlaceRow.canBeNearby() = name.isEmpty() || language.startsWith(PlaceName.NEARBY)

    /** What this point is called, in the language of the app. Null when the phone does not know it and no town is in the area. */
    suspend fun nameOf(point: GridPoint): PlaceName? = nameOf(point, language())

    private suspend fun nameOf(point: GridPoint, locale: Locale): PlaceName? = nameFromPhone(point, locale) ?: nameOfArea(point, locale)

    /** Without a service, a connection, or an answer. */
    private suspend fun nameOfArea(point: GridPoint, locale: Locale): PlaceName? =
        finder.nearestTown(point, locale)?.let { PlaceName(nearby(it), region = null, country = null, countryCode = null, isNearby = true) }

    /** The place name service of the phone. In Chinese it only knows the countries: "Paris, 法国". */
    private suspend fun nameFromPhone(point: GridPoint, locale: Locale): PlaceName? {
        val name = names.nameOf(point) ?: return null
        if (locale.language != CHINESE) return name
        return name.copy(name = finder.translated(name.name, null, point, locale, ask = false)?.name ?: name.name)
    }

    /**
     * Finds out where the phone is, loads the weather there and saves the place. Returns null when the
     * phone cannot be found now and never was.
     *
     * Two things protect the saved forecast. A small move changes nothing: less than 2 km, plus the
     * uncertainty of the position, because an approximate position jumps while the phone lies still.
     * And after a real move the old place stays until there is a forecast for the new one, so that
     * the screen is not empty without a connection.
     *
     * @param background use the last known position when it is recent, to save battery.
     * @param load gets the forecast of the place. Returns its time zone, or null when there is no forecast.
     */
    suspend fun updateCurrentLocation(background: Boolean, load: suspend (GridPoint) -> String?): Place? = updating.withLock {
        val saved = places.currentLocation()
        val savedPoint = saved?.toPlace()?.point
        val position = location.locate(background)
        val target = position?.point?.takeIf { savedPoint == null || savedPoint.distanceKm(it) >= MIN_MOVE_KM + position.uncertaintyKm }
            ?: savedPoint ?: return@withLock null

        // The very first time there is nothing to keep, so the place appears at once and its name follows.
        if (saved == null) places.put(row(target))
        val timezone = load(target)
        val moved = target != savedPoint
        if (moved && saved != null && timezone == null) return@withLock saved.toPlace()

        // Read again, because its name can have changed with the language in the meantime.
        val current = places.currentLocation()
        val row = (if (moved || current == null) row(target, current?.id ?: 0) else current).let { it.copy(timezone = timezone ?: it.timezone) }
        val locale = language()
        val name = newName(row, target, locale)
        places.put(
            when {
                name != null -> row.copy(
                    name = name.name, region = name.region, country = name.country, countryCode = name.countryCode,
                    language = name.savedLanguage(locale),
                )
                position == null -> row
                else -> row.copy(updatedAt = clock.instant().epochSecond)
            },
        )
        places.currentLocation()?.toPlace()
    }

    /** Null when the name can stay. Nobody is asked again for a place that has its name. "Near Paris" is no such name. */
    private suspend fun newName(row: PlaceRow, point: GridPoint, locale: Locale): PlaceName? {
        if (row.name.isNotEmpty() && row.language == locale.language) return null
        nameFromPhone(point, locale)?.let { return it }
        val isKnown = !row.canBeNearby() || (row.name.isNotEmpty() && row.language == PlaceName.NEARBY + locale.language)
        return if (isKnown) null else nameOfArea(point, locale)
    }

    private fun row(point: GridPoint, id: Long = 0) = PlaceRow(
        id = id,
        isCurrentLocation = true,
        name = "",
        region = null,
        country = null,
        countryCode = null,
        // Until the forecast says more.
        timezone = ZoneId.systemDefault().id,
        gridId = point.id,
        sortOrder = 0,
        updatedAt = clock.instant().epochSecond,
    )

    companion object {
        /** Each one costs requests every hour, and nobody swipes through more pages. */
        const val MOST_PLACES = 20
        private const val MIN_MOVE_KM = 2.0
    }
}
