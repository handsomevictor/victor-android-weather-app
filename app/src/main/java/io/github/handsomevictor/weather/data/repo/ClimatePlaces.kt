package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.ClimateDao
import io.github.handsomevictor.weather.data.local.ClimatePlaceRow
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.location.PlaceName
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Clock
import java.util.Locale

/** So many places fit side by side. */
const val MOST_CLIMATE_PLACES = 3

/** @param slot which colour and line it has, from 0 to 2. It keeps them when another place is removed. */
data class ShownPlace(val place: Place, val slot: Int)

/**
 * Which places are on the climate page. Looking at the climate of a place does not add it to the saved
 * places. The ones that the user has looked at stay in a list of their own, because they work without a connection.
 */
class ClimatePlaces(
    private val dao: ClimateDao,
    savedPlaces: Flow<List<Place>>,
    private val finder: PlaceFinder,
    private val clock: Clock,
    /** Their names are on the climate pages too, also when the weather page has not been open since the language has changed. */
    private val translateSaved: suspend () -> Unit = {},
    /** What the phone calls a point, in the language of the app. */
    private val nameOf: suspend (GridPoint) -> PlaceName? = { null },
) {
    /** The saved places. The current location can stand a little beside its real position, see [orNearby]. */
    val saved: Flow<List<Place>> = combine(savedPlaces, dao.observePlaces()) { saved, rows -> saved.map { it.orNearby(rows, saved) } }
        .distinctUntilChanged()

    private val changing = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)

    /**
     * Another page has asked for a place, so the climate page starts from the beginning. This waits for the climate page
     * when it does not exist yet: after a restart it would come back as it was before, with another month and scrolled down.
     */
    val opened: Flow<Unit> = requests.receiveAsFlow()

    /** As long as the user has not chosen one, it is the first saved place. Empty when there is none. */
    val shown: Flow<List<ShownPlace>> = combine(dao.observePlaces(), saved) { rows, saved ->
        val chosen = rows.filter { it.slot != null }.sortedBy { it.position }.map { row ->
            // The name of the current location can come later than the place.
            val same = saved.firstOrNull { it.point.id == row.gridId && it.name.isNotEmpty() }
            ShownPlace(same ?: row.toPlace(), row.slot ?: 0)
        }
        chosen.ifEmpty { saved.take(1).map { ShownPlace(it, slot = 0) } }
    }.distinctUntilChanged()

    /** Everything that the user has looked at, the last one first. */
    val lookedAt: Flow<List<Place>> = combine(dao.observePlaces(), saved) { rows, _ -> rows.map { it.toPlace() } }.distinctUntilChanged()

    /** Shows only this place. */
    suspend fun open(place: Place) {
        val near = nearby(place)
        change { listOf(ShownPlace(near, slot = 0)) }
        requests.trySend(Unit)
    }

    /** The same place, but the current location can stand where a history is that is good enough, see [orNearby]. */
    suspend fun nearby(place: Place): Place = place.orNearby(dao.places(), saved.first())

    /** Puts [place] where [old] was, with the same colour. */
    suspend fun replace(old: GridPoint, place: Place) = change { shown ->
        shown.filter { it.place.point != place.point || it.place.point == old }
            .map { if (it.place.point == old) it.copy(place = place) else it }
    }

    suspend fun add(place: Place) = change { shown ->
        val free = (0..<MOST_CLIMATE_PLACES).firstOrNull { slot -> shown.none { it.slot == slot } }
        if (free == null || shown.any { it.place.point == place.point }) shown else shown + ShownPlace(place, free)
    }

    suspend fun remove(point: GridPoint) = change { shown -> shown.filter { it.place.point != point }.ifEmpty { shown } }

    /** To be called before a place from the search is put on the page, because the search knows more than a [Place]. */
    suspend fun remember(found: FoundPlace): Place = changing.withLock {
        val place = Place(
            0, isCurrentLocation = false, found.name, found.region, found.country, found.countryCode, found.timezone.orEmpty(), found.point,
        )
        val row = dao.places().find { it.gridId == found.point.id }
        val new = row(place, row?.slot, row?.position ?: 0, row).copy(
            name = found.name, region = found.region, country = found.country, countryCode = found.countryCode,
            language = found.language, geonamesId = found.geonamesId,
        )
        dao.putPlaces(listOf(new))
        new.toPlace()
    }

    /** Gives all places their names in this language. A name that nobody knows now stays until this is called again. */
    suspend fun translateNames(locale: Locale) = coroutineScope {
        launch { translateSaved() }
        // First what the app knows itself, so that most names change at once.
        for (ask in listOf(false, true)) {
            for (row in dao.places()) {
                if (row.name.isEmpty() || row.language == locale.language) continue
                val name = translated(row, locale, ask) ?: continue
                if (name.isNearby && !row.language.startsWith(PlaceName.NEARBY)) continue
                // Not in the middle of [look] or [change], which read a row and write it again.
                changing.withLock { dao.setName(row.gridId, name.name, name.region, name.country, name.savedLanguage(locale)) }
            }
        }
    }

    private suspend fun translated(row: ClimatePlaceRow, locale: Locale, ask: Boolean): PlaceName? {
        val point = GridPoint.parse(row.gridId)
        val found = try {
            finder.translated(row.name, row.geonamesId, point, locale, ask)
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
        // A place without a number has its name from the phone: the user was there.
        return found?.run { PlaceName(name, region, country, countryCode) } ?: if (ask && row.geonamesId == null) nameOf(point) else null
    }

    /** Remembers that the user has seen this place. The oldest ones make room, with everything that is saved about them. */
    suspend fun look(place: Place) = changing.withLock {
        val row = dao.places().find { it.gridId == place.point.id }
        dao.putPlaces(listOf(row(place, row?.slot, row?.position ?: 0, row)))
        dao.keepNewestPlaces(MOST_REMEMBERED)
    }

    private suspend fun change(new: (List<ShownPlace>) -> List<ShownPlace>) = changing.withLock {
        val before = shown.first()
        val after = new(before)
        if (after == before) return@withLock
        val kept = after.map { it.place.point.id }.toSet()
        val rows = dao.places()
        val removed = rows.filter { it.slot != null && it.gridId !in kept }.map { it.copy(slot = null) }
        val new = after.mapIndexed { position, (place, slot) -> row(place, slot, position, rows.find { it.gridId == place.point.id }) }
        dao.putPlaces(removed + new)
    }

    /**
     * @param before what is saved about the place. It keeps its name: [place] can come from a page that still has the one in
     *   the language before, because [translateNames] runs at the same time.
     */
    private suspend fun row(place: Place, slot: Int?, position: Int, before: ClimatePlaceRow?): ClimatePlaceRow {
        val timezone = place.timezone.ifEmpty { before?.timezone.orEmpty() }
        val now = clock.instant().epochSecond
        if (before != null && before.name.isNotEmpty() && !before.language.startsWith(PlaceName.NEARBY)) {
            return before.copy(timezone = timezone, lookedAt = now, slot = slot, position = position)
        }
        val saved = dao.savedPlace(place.point.id, place.name)
        return ClimatePlaceRow(
            gridId = place.point.id,
            name = place.name,
            region = place.region,
            country = place.country,
            countryCode = place.countryCode,
            timezone = timezone,
            lookedAt = now,
            slot = slot,
            position = position,
            language = saved?.language.orEmpty(),
            geonamesId = saved?.geonamesId,
        )
    }

    /**
     * The current location moves with the user, by some kilometers every day, and the climate stays the same on the
     * way. So a point nearby that the user has looked at before is used again, instead of loading another history.
     */
    private fun Place.orNearby(rows: List<ClimatePlaceRow>, saved: List<Place>): Place {
        if (!isCurrentLocation) return this
        val others = saved.filter { !it.isCurrentLocation }.map { it.point }
        val near = rows.map { GridPoint.parse(it.gridId) }.filter { it !in others && it.distanceKm(point) <= SAME_CLIMATE_KM }
        return copy(point = near.minByOrNull { it.distanceKm(point) } ?: return this)
    }

    private companion object {
        /** About 160 KB each. */
        const val MOST_REMEMBERED = 20

        /** The source has one value for every 9 km. */
        const val SAME_CLIMATE_KM = 9.0
    }
}
