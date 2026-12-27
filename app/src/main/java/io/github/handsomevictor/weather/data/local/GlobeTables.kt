package io.github.handsomevictor.weather.data.local

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** The list of the pictures of the globe that the app uses now, as it came. There is at most one row. The pictures are files. */
@Entity(tableName = "globe_manifest")
data class GlobeManifestRow(@PrimaryKey val id: Int = 0, val fetchedAt: Long, val json: String)

@Dao
interface GlobeManifestDao {
    @Query("SELECT * FROM globe_manifest")
    fun observe(): Flow<GlobeManifestRow?>

    @Query("SELECT * FROM globe_manifest")
    suspend fun get(): GlobeManifestRow?

    @Upsert
    suspend fun put(row: GlobeManifestRow)

    @Query("DELETE FROM globe_manifest")
    suspend fun delete()
}
