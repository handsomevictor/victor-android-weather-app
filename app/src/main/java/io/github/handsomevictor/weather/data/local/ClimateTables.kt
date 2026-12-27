package io.github.handsomevictor.weather.data.local

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.DayClimate
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** The weather of one day in the past. It never changes, so it is loaded once and stays. */
@Entity(tableName = "history_daily", primaryKeys = ["gridId", "date"])
data class HistoryRow(
    val gridId: String,
    /** A date at the place, as the number of days since 1970-01-01. */
    val date: Long,
    val maxTemperature: Double?,
    val minTemperature: Double?,
    val meanTemperature: Double?,
    val precipitation: Double?,
    val snowfall: Double?,
    val snowDepth: Double?,
    val windGusts: Double?,
    val sunshine: Double?,
    val daylight: Double?,
) {
    fun toDay() = DayClimate(
        LocalDate.ofEpochDay(date), maxTemperature, minTemperature, meanTemperature,
        precipitation, snowfall, snowDepth, windGusts, sunshine, daylight,
    )
}

fun DayClimate.toRow(gridId: String) = HistoryRow(
    gridId, date.toEpochDay(), maxTemperature, minTemperature, meanTemperature,
    precipitation, snowfall, snowDepth, windGusts, sunshine, daylight,
)

/**
 * Up to which day a year is there. Written together with its days: when the app is stopped in the middle of
 * a download, the year has no row here, and the next download starts with it.
 */
@Entity(tableName = "history_years", primaryKeys = ["gridId", "year"])
data class HistoryYearRow(val gridId: String, val year: Int, val lastDay: Long) {
    val isFull: Boolean get() = lastDay == LocalDate.of(year, 12, 31).toEpochDay()
}

/** The user has cancelled the download of this place. Only the user starts it again, also after a restart of the app. */
@Entity(tableName = "history_stops")
data class HistoryStopRow(@PrimaryKey val gridId: String)

/** The statistics of one month, so that they are calculated only once. */
@Entity(tableName = "climate_stats", primaryKeys = ["gridId", "month", "yearCount"])
data class ClimateStatsRow(
    val gridId: String,
    /** From 1 to 12. */
    val month: Int,
    val yearCount: Int,
    /** "2023,2024,2025". With other years than these, the row is out of date. */
    val years: String,
    /** A MonthClimate. */
    val json: String,
)

/** A place whose climate the user has looked at. It is not one of the saved places. */
@Entity(tableName = "climate_places")
data class ClimatePlaceRow(
    @PrimaryKey val gridId: String,
    /** Empty when the name of the current location is not known. */
    val name: String,
    val region: String?,
    val country: String?,
    val countryCode: String?,
    /** Empty until the first answer of the source, for a city that the app knows itself. */
    val timezone: String,
    val lookedAt: Long,
    /** Which colour the place has while it is on the page. Null when it is not on the page. */
    val slot: Int?,
    /** The order on the page. */
    val position: Int,
    /** In which language the names are written: "zh". Empty when it is not known. */
    val language: String = "",
    /** The number of the place at GeoNames, to find its name in another language. */
    val geonamesId: Long? = null,
) {
    fun toPlace() = Place(0, isCurrentLocation = false, name, region, country, countryCode, timezone, GridPoint.parse(gridId))
}

@Dao
interface ClimateDao {
    @Query("SELECT * FROM history_years WHERE gridId = :gridId ORDER BY year")
    fun observeYears(gridId: String): Flow<List<HistoryYearRow>>

    @Query("SELECT * FROM history_years WHERE gridId = :gridId ORDER BY year")
    suspend fun years(gridId: String): List<HistoryYearRow>

    @Query("SELECT * FROM history_daily WHERE gridId = :gridId AND date BETWEEN :from AND :to ORDER BY date")
    suspend fun days(gridId: String, from: Long, to: Long): List<HistoryRow>

    @Query("SELECT * FROM history_daily WHERE gridId = :gridId AND date = :date")
    fun observeDay(gridId: String, date: Long): Flow<HistoryRow?>

    @Query("SELECT count(*) FROM history_daily WHERE gridId = :gridId AND date = :date")
    suspend fun countDay(gridId: String, date: Long): Int

    @Query("SELECT * FROM climate_stats WHERE gridId = :gridId AND yearCount = :yearCount ORDER BY month")
    suspend fun stats(gridId: String, yearCount: Int): List<ClimateStatsRow>

    @Upsert
    suspend fun putDays(rows: List<HistoryRow>)

    @Upsert
    suspend fun putYear(row: HistoryYearRow)

    @Upsert
    suspend fun putStats(rows: List<ClimateStatsRow>)

    /** All or nothing, see [HistoryYearRow]. */
    @Transaction
    suspend fun addToYear(days: List<HistoryRow>, year: HistoryYearRow) {
        putDays(days)
        putYear(year)
    }

    @Upsert
    suspend fun putStop(row: HistoryStopRow)

    @Query("DELETE FROM history_stops WHERE gridId = :gridId")
    suspend fun deleteStop(gridId: String)

    @Query("SELECT count(*) FROM history_stops WHERE gridId = :gridId")
    suspend fun countStops(gridId: String): Int

    @Query("SELECT * FROM climate_places ORDER BY lookedAt DESC")
    fun observePlaces(): Flow<List<ClimatePlaceRow>>

    @Query("SELECT * FROM climate_places")
    suspend fun places(): List<ClimatePlaceRow>

    /** The same place in the list of the weather page, which knows its number and the language of its name. */
    @Query("SELECT * FROM places WHERE gridId = :gridId AND name = :name LIMIT 1")
    suspend fun savedPlace(gridId: String, name: String): PlaceRow?

    @Upsert
    suspend fun putPlaces(rows: List<ClimatePlaceRow>)

    @Query("UPDATE climate_places SET timezone = :timezone WHERE gridId = :gridId AND timezone != :timezone")
    suspend fun setTimezone(gridId: String, timezone: String)

    @Query("UPDATE climate_places SET name = :name, region = :region, country = :country, language = :language WHERE gridId = :gridId")
    suspend fun setName(gridId: String, name: String, region: String?, country: String?, language: String)

    @Transaction
    suspend fun keepNewestPlaces(count: Int) {
        deleteOlderPlaces(count)
        deleteUnused()
    }

    /** Only the history of the saved places, and of the ones in climate_places, is kept. */
    @Transaction
    suspend fun deleteUnused() {
        deleteUnusedYears()
        deleteUnusedDays()
        deleteUnusedStats()
        deleteUnusedStops()
    }

    @Query(
        "DELETE FROM climate_places WHERE slot IS NULL " +
            "AND gridId NOT IN (SELECT gridId FROM climate_places ORDER BY lookedAt DESC LIMIT :count)",
    )
    suspend fun deleteOlderPlaces(count: Int)

    @Query("DELETE FROM history_years WHERE gridId NOT IN (SELECT gridId FROM places UNION SELECT gridId FROM climate_places)")
    suspend fun deleteUnusedYears()

    @Query("DELETE FROM history_daily WHERE gridId NOT IN (SELECT gridId FROM places UNION SELECT gridId FROM climate_places)")
    suspend fun deleteUnusedDays()

    @Query("DELETE FROM climate_stats WHERE gridId NOT IN (SELECT gridId FROM places UNION SELECT gridId FROM climate_places)")
    suspend fun deleteUnusedStats()

    @Query("DELETE FROM history_stops WHERE gridId NOT IN (SELECT gridId FROM places UNION SELECT gridId FROM climate_places)")
    suspend fun deleteUnusedStops()
}
