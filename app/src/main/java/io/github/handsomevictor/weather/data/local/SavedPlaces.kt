package io.github.handsomevictor.weather.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction

/** A deleted place and what was saved for it, so that everything can come back without a connection. */
data class RemovedPlace(
    val place: PlaceRow,
    val forecasts: List<ForecastRow>,
    val observation: ObservationRow?,
    val trend: SeasonalRow?,
    val history: RemovedHistory,
    val alerts: RemovedAlerts,
)

/** The places that the user has chosen. The place where the phone is belongs to [PlaceDao] and is never touched here. */
@Dao
interface SavedPlaceDao : RemovedAlertsDao, RemovedHistoryDao {
    @Query("SELECT * FROM places WHERE isCurrentLocation = 0 ORDER BY sortOrder, id")
    suspend fun all(): List<PlaceRow>

    @Insert
    suspend fun insert(row: PlaceRow): Long

    @Query("DELETE FROM places WHERE id = :id AND isCurrentLocation = 0")
    suspend fun delete(id: Long)

    @Query("UPDATE places SET sortOrder = :order WHERE id = :id")
    suspend fun setOrder(id: Long, order: Int)

    @Query("SELECT * FROM forecast WHERE gridId = :gridId")
    suspend fun forecasts(gridId: String): List<ForecastRow>

    @Query("SELECT * FROM observations WHERE gridId = :gridId")
    suspend fun observation(gridId: String): ObservationRow?

    @Query("SELECT * FROM seasonal WHERE gridId = :gridId")
    suspend fun trend(gridId: String): SeasonalRow?

    /** The phone can be at the same place, and then there may be a newer forecast already. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(rows: List<ForecastRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(row: ObservationRow)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(row: SeasonalRow)

    @Query("SELECT EXISTS (SELECT 1 FROM places WHERE gridId = :gridId)")
    suspend fun isUsed(gridId: String): Boolean

    @Query("DELETE FROM forecast WHERE gridId = :gridId")
    suspend fun deleteForecasts(gridId: String)

    @Query("DELETE FROM observations WHERE gridId = :gridId")
    suspend fun deleteObservation(gridId: String)

    @Query("DELETE FROM seasonal WHERE gridId = :gridId")
    suspend fun deleteTrend(gridId: String)

    /** Puts a place at a position among the saved ones, 0 is the first. */
    @Transaction
    suspend fun move(id: Long, to: Int) {
        val ids = all().map { it.id }.toMutableList()
        if (!ids.remove(id)) return
        ids.add(to.coerceIn(0, ids.size), id)
        ids.forEachIndexed { order, place -> setOrder(place, order) }
    }

    /**
     * Deletes the place, its weather and its alerts in one step, so that nothing stays when the app is closed right now. Null when
     * there is no such place.
     */
    @Transaction
    suspend fun remove(id: Long): RemovedPlace? {
        val row = all().firstOrNull { it.id == id } ?: return null
        val grid = row.gridId
        delete(id)
        val alerts = removeAlertsOf(PlacePosition(id, grid))
        val removed = RemovedPlace(row, forecasts(grid), observation(grid), trend(grid), history(grid), alerts)
        forgetUnused(grid)
        return removed
    }

    /** Unless the user has added the same place again in the meantime. See PlaceRepository.add about two places at one grid point. */
    @Transaction
    suspend fun restore(removed: RemovedPlace) {
        if (all().any { it.gridId == removed.place.gridId && !it.hasOtherAlertsThan(removed.place.exactZones) }) return
        insert(removed.place)
        insertMissing(removed.forecasts)
        removed.observation?.let { insertMissing(it) }
        removed.trend?.let { insertMissing(it) }
        restoreHistory(removed.history)
        restoreAlerts(removed.alerts)
    }

    /** Deletes the weather of a grid point, unless a place is there. PlaceCachesTest looks at every table of the database. */
    @Transaction
    suspend fun forgetUnused(gridId: String) {
        if (isUsed(gridId)) return
        deleteForecasts(gridId)
        deleteObservation(gridId)
        deleteTrend(gridId)
    }
}
