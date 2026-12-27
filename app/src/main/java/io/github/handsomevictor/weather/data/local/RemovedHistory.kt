package io.github.handsomevictor.weather.data.local

import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction

/** The past of a deleted place: "this day last year" on its page, and the years of the climate page. */
data class RemovedHistory(
    val days: List<HistoryRow>,
    val years: List<HistoryYearRow>,
    val stats: List<ClimateStatsRow>,
    val stop: HistoryStopRow?,
)

/** [ClimateDao.deleteUnused] deletes these rows. They come back when the user takes the deletion back. */
interface RemovedHistoryDao {
    @Query("SELECT * FROM history_daily WHERE gridId = :gridId")
    suspend fun historyDays(gridId: String): List<HistoryRow>

    @Query("SELECT * FROM history_years WHERE gridId = :gridId")
    suspend fun historyYears(gridId: String): List<HistoryYearRow>

    @Query("SELECT * FROM climate_stats WHERE gridId = :gridId")
    suspend fun historyStats(gridId: String): List<ClimateStatsRow>

    @Query("SELECT * FROM history_stops WHERE gridId = :gridId")
    suspend fun historyStop(gridId: String): HistoryStopRow?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingDays(rows: List<HistoryRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingYears(rows: List<HistoryYearRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingStats(rows: List<ClimateStatsRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingStop(row: HistoryStopRow)

    @Transaction
    suspend fun history(gridId: String) = RemovedHistory(historyDays(gridId), historyYears(gridId), historyStats(gridId), historyStop(gridId))

    @Transaction
    suspend fun restoreHistory(removed: RemovedHistory) {
        // The days first: a year in its table says that all of its days are there.
        insertMissingDays(removed.days)
        insertMissingYears(removed.years)
        insertMissingStats(removed.stats)
        removed.stop?.let { insertMissingStop(it) }
    }
}
