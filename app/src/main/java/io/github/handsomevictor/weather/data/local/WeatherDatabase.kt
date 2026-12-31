package io.github.handsomevictor.weather.data.local

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Upsert
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.meteofrance.Station
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.StationObservation
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Everything the app shows comes from here. All times are UTC epoch seconds, and all places are
 * grid points, see [GridPoint.id].
 */
@Database(
    entities = [
        PlaceRow::class, ForecastRow::class, StationRow::class, ObservationRow::class, GeocodeRow::class, RefreshLogRow::class,
        HistoryRow::class, HistoryYearRow::class, HistoryStopRow::class, ClimateStatsRow::class, ClimatePlaceRow::class,
        GlobeManifestRow::class,
        SeasonalRow::class,
        AlertRow::class, AlertMatchRow::class, AlertSourceRow::class, AlertMessageRow::class, AlertCountryRow::class,
        AlertLogRow::class, AlertDetectionRow::class,
    ],
    version = 2,
)
abstract class WeatherDatabase : RoomDatabase() {
    abstract fun places(): PlaceDao
    abstract fun savedPlaces(): SavedPlaceDao
    abstract fun forecasts(): ForecastDao
    abstract fun observations(): ObservationDao
    abstract fun geocodes(): GeocodeDao
    abstract fun refreshLog(): RefreshLogDao
    abstract fun climate(): ClimateDao
    abstract fun globeManifest(): GlobeManifestDao
    abstract fun seasonal(): SeasonalDao
    abstract fun alerts(): AlertDao
}

/**
 * The tables stay the same. Until 0.1.1, the place where the phone is could get the name of the town where it was before, and kept it. Nobody can
 * see that from the outside, so this name is looked for once more.
 */
internal val LOOK_FOR_NAME_AGAIN = object : Migration(1, 2) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE places SET name = '', region = NULL, country = NULL, language = '' WHERE isCurrentLocation = 1")
    }
}

@Entity(tableName = "places")
data class PlaceRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Exactly one row at most: the place where the phone is. */
    val isCurrentLocation: Boolean,
    /** Empty when the name of the current location is not known. */
    val name: String,
    val region: String?,
    val country: String?,
    val countryCode: String?,
    val timezone: String,
    val gridId: String,
    val sortOrder: Int,
    val updatedAt: Long,
    /** In which language the names are written: "zh". */
    val language: String = "",
    /** The number of a saved place at GeoNames, to find its name in another language. */
    val geonamesId: Long? = null,
    /** The French zones where the app has looked for alerts. See PlaceZones. */
    val alertZones: String? = null,
    /**
     * The codes of the French alert zones, as in "29 2910". They were found with the exact position when the user added the place.
     * Nothing else knows that position afterwards. Empty outside of France, null when it was not known.
     */
    val exactZones: String? = null,
) {
    fun toPlace() = Place(id, isCurrentLocation, name, region, country, countryCode, timezone, GridPoint.parse(gridId))
}

@Dao
interface PlaceDao {
    /** The current location first, then the order of the user. */
    @Query("SELECT * FROM places ORDER BY isCurrentLocation DESC, sortOrder, id")
    fun observeAll(): Flow<List<PlaceRow>>

    @Query("SELECT * FROM places WHERE isCurrentLocation = 1")
    suspend fun currentLocation(): PlaceRow?

    @Upsert
    suspend fun put(row: PlaceRow)

    @Query("UPDATE places SET timezone = :timezone WHERE id = :id AND timezone != :timezone")
    suspend fun setTimezone(id: Long, timezone: String)

    @Query("SELECT * FROM places WHERE language != :language ORDER BY isCurrentLocation DESC, sortOrder, id")
    suspend fun inOtherLanguages(language: String): List<PlaceRow>

    /**
     * Only while the place is still at [gridId]: to find a name takes some seconds, and the phone can move in the meantime.
     *
     * @return 0 when it is somewhere else now, or gone.
     */
    @Query("UPDATE places SET name = :name, region = :region, country = :country, language = :language WHERE id = :id AND gridId = :gridId")
    suspend fun setName(id: Long, gridId: String, name: String, region: String?, country: String?, language: String): Int
}

/** The answer of the source as it came, with a few columns to look at. */
@Entity(tableName = "forecast", primaryKeys = ["gridId", "detail"])
data class ForecastRow(
    val gridId: String,
    /** A name of ForecastDetail. The small answer for widgets does not replace the full one. */
    val detail: String,
    val fetchedAt: Long,
    val timezone: String,
    val temperature: Double?,
    val weatherCode: Int?,
    val json: String,
)

@Dao
interface ForecastDao {
    @Query("SELECT * FROM forecast WHERE gridId = :gridId")
    fun observe(gridId: String): Flow<List<ForecastRow>>

    @Query("SELECT fetchedAt FROM forecast WHERE gridId = :gridId AND detail = :detail")
    suspend fun fetchedAt(gridId: String, detail: String): Long?

    @Query("SELECT timezone FROM forecast WHERE gridId = :gridId ORDER BY fetchedAt DESC LIMIT 1")
    suspend fun timezone(gridId: String): String?

    @Upsert
    suspend fun put(row: ForecastRow)

    /** Only for debug builds: makes all forecasts as old as wanted. */
    @Query("UPDATE forecast SET fetchedAt = :fetchedAt")
    suspend fun setFetchedAt(fetchedAt: Long)

    /** Every move of the phone leaves a forecast behind. */
    @Query("DELETE FROM forecast WHERE fetchedAt < :before AND gridId NOT IN (SELECT gridId FROM places)")
    suspend fun deleteUnused(before: Long)
}

@Entity(tableName = "stations")
data class StationRow(@PrimaryKey val id: String, val name: String, val latitude: Double, val longitude: Double, val fetchedAt: Long) {
    fun toStation() = Station(id, name, GridPoint.of(latitude, longitude))
}

/** The newest observation for a place. */
@Entity(tableName = "observations")
data class ObservationRow(
    @PrimaryKey val gridId: String,
    val stationId: String,
    val stationName: String,
    val distanceKm: Double,
    val time: Long,
    val temperature: Double?,
    val windSpeed: Double?,
    val windDirection: Int?,
    val windGusts: Double?,
    val humidity: Int?,
    val precipitation: Double?,
    val pressure: Double?,
    val fetchedAt: Long,
) {
    fun toObservation() = StationObservation(
        stationId, stationName, distanceKm, Instant.ofEpochSecond(time),
        temperature, windSpeed, windDirection, windGusts, humidity, precipitation, pressure,
    )
}

fun StationObservation.toRow(point: GridPoint, fetchedAt: Instant) = ObservationRow(
    point.id, stationId, stationName, distanceKm, time.epochSecond,
    temperature, windSpeed, windDirection, windGusts, humidity, precipitation, pressure, fetchedAt.epochSecond,
)

@Dao
interface ObservationDao {
    @Query("SELECT * FROM observations WHERE gridId = :gridId")
    fun observe(gridId: String): Flow<ObservationRow?>

    @Query("SELECT * FROM observations WHERE gridId = :gridId")
    suspend fun get(gridId: String): ObservationRow?

    @Upsert
    suspend fun put(row: ObservationRow)

    @Query("DELETE FROM observations WHERE fetchedAt < :before AND gridId NOT IN (SELECT gridId FROM places)")
    suspend fun deleteUnused(before: Long)

    @Query("SELECT * FROM stations WHERE latitude BETWEEN :south AND :north AND longitude BETWEEN :west AND :east")
    suspend fun stationsWithin(south: Double, north: Double, west: Double, east: Double): List<StationRow>

    @Query("SELECT min(fetchedAt) FROM stations")
    suspend fun stationsFetchedAt(): Long?

    @Query("DELETE FROM stations")
    suspend fun deleteStations()

    @Insert
    suspend fun insertStations(rows: List<StationRow>)

    @Transaction
    suspend fun replaceStations(rows: List<StationRow>) {
        deleteStations()
        insertStations(rows)
    }
}

/** Answers of the place search. */
@Entity(tableName = "geocode_cache", primaryKeys = ["query", "language"])
data class GeocodeRow(val query: String, val language: String, val fetchedAt: Long, val json: String)

@Dao
interface GeocodeDao {
    @Query("SELECT * FROM geocode_cache WHERE query = :query AND language = :language")
    suspend fun get(query: String, language: String): GeocodeRow?

    @Upsert
    suspend fun put(row: GeocodeRow)

    @Query("SELECT max(fetchedAt) FROM geocode_cache")
    suspend fun newest(): Long?

    @Query("DELETE FROM geocode_cache WHERE fetchedAt < :before")
    suspend fun deleteOlderThan(before: Long)
}

/** The newest refreshes of the widgets, so that the user can see whether the phone lets them happen. */
@Entity(tableName = "refresh_log")
data class RefreshLogRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    /** A name of RefreshTrigger. */
    val trigger: String,
    /** A name of RefreshOutcome. */
    val outcome: String,
)

@Dao
interface RefreshLogDao {
    @Query("SELECT * FROM refresh_log ORDER BY id DESC")
    fun observe(): Flow<List<RefreshLogRow>>

    @Insert
    suspend fun insert(row: RefreshLogRow)

    @Query(
        "DELETE FROM refresh_log WHERE `trigger` IN (:kind) AND id NOT IN " +
            "(SELECT id FROM refresh_log WHERE `trigger` IN (:kind) ORDER BY id DESC LIMIT :count)",
    )
    suspend fun keepNewest(count: Int, kind: List<String>)

    /** @param kind only rows with one of these triggers make room for the new one. */
    @Transaction
    suspend fun add(row: RefreshLogRow, keep: Int, kind: List<String>) {
        insert(row)
        keepNewest(keep, kind)
    }
}
