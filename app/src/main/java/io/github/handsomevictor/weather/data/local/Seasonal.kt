package io.github.handsomevictor.weather.data.local

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** The trend of the next weeks, as it came from the source. */
@Entity(tableName = "seasonal")
data class SeasonalRow(@PrimaryKey val gridId: String, val fetchedAt: Long, val json: String)

@Dao
interface SeasonalDao {
    @Query("SELECT * FROM seasonal WHERE gridId = :gridId")
    fun observe(gridId: String): Flow<SeasonalRow?>

    @Query("SELECT fetchedAt FROM seasonal WHERE gridId = :gridId")
    suspend fun fetchedAt(gridId: String): Long?

    @Upsert
    suspend fun put(row: SeasonalRow)

    @Query("SELECT EXISTS (SELECT 1 FROM places WHERE gridId = :gridId)")
    suspend fun isUsed(gridId: String): Boolean

    /** The user can have deleted the place while its trend was on the way. */
    @Transaction
    suspend fun putIfUsed(row: SeasonalRow) {
        if (isUsed(row.gridId)) put(row)
    }

    /** Every move of the phone leaves a trend behind. */
    @Query("DELETE FROM seasonal WHERE fetchedAt < :before AND gridId NOT IN (SELECT gridId FROM places)")
    suspend fun deleteUnused(before: Long)
}
