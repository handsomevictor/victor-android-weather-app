package io.github.handsomevictor.weather.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** One alert: what the source says about it, and what the user knows about it. */
@Entity(tableName = "alerts")
data class AlertRow(
    /** See AlertKey.id. */
    @PrimaryKey val id: String,
    /** An AlertState as JSON. */
    val state: String,
    /** The places that its notification has to name: the id and the name, one place in each line. */
    val places: String,
    /** Those that it named the last time. */
    val shownPlaces: String,
    /** See PendingNotification. */
    val revision: Long,
    val soundsSince: Long,
    /** See TrackedAlert. */
    val isUnconfirmed: Boolean,
)

/** An alert that concerns this position. */
@Entity(tableName = "alert_matches", primaryKeys = ["gridId", "alertId"])
data class AlertMatchRow(val gridId: String, val alertId: String) {
    companion object {
        /**
         * Instead of a position: the current location is or was in the area of the alert. It can come back, and then the alert must not
         * sound again.
         */
        const val CURRENT_LOCATION = "current location"
    }
}

/** What the app keeps of the last answer of a source for a whole country, as JSON. */
@Entity(tableName = "alert_sources")
data class AlertSourceRow(@PrimaryKey val id: String, val updatedAt: Long, val content: String)

/** A message of the public alert server, cut to one cell of the map. */
@Entity(tableName = "alert_messages", primaryKeys = ["cell", "name"])
data class AlertMessageRow(
    val cell: String,
    /** The one that the server uses. */
    val name: String,
    /** A CapMessage as JSON. Empty when it says nothing: a test, not readable, or replaced by another one. */
    val content: String,
    /** When the server stopped listing it. Null while it does. */
    val missingSince: Long?,
)

/** A country of a place, and whether the public alert server has its official alerts. */
@Entity(tableName = "alert_countries")
data class AlertCountryRow(
    /** As in "US". */
    @PrimaryKey val code: String,
    val isCovered: Boolean,
    val updatedAt: Long,
)

/** One check, also when it failed. The names of the times are those of docs/06-notifications.md. */
@Entity(tableName = "alert_log")
data class AlertLogRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "checked_at") val checkedAt: Long,
    /** The time that the source gives for its newest data. */
    @ColumnInfo(name = "source_updated_at") val sourceUpdatedAt: Long?,
    /** Null when it has brought nothing new. */
    @ColumnInfo(name = "detected_at") val detectedAt: Long?,
    /** When the first notification went out that says something of what it has found. */
    @ColumnInfo(name = "notified_at") val notifiedAt: Long?,
    /** "Updated", "Unchanged", or a name of AlertFailure. */
    val result: String,
    /** A name of CheckReason. */
    val reason: String,
    /** Names of AlertProvider: who has answered. */
    val providerInFrance: String?,
    val providerElsewhere: String?,
    /** Who could not be used and why, as in "VigilanceArchive=NoConnection", with a blank between two of them. */
    val failures: String,
)

/** A new alert, or a change that the source has published. */
@Entity(tableName = "alert_detections")
data class AlertDetectionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val checkId: Long,
    val alertId: String,
    /** Names of AlertAction, AlertLevel and Phenomenon. */
    val action: String,
    val level: String,
    val phenomenon: String,
    val areaName: String,
    @ColumnInfo(name = "source_updated_at") val sourceUpdatedAt: Long,
    @ColumnInfo(name = "detected_at") val detectedAt: Long,
    /** When the first notification went out that says it. Null while there was none. */
    @ColumnInfo(name = "notified_at") val notifiedAt: Long?,
    /** At that time there was something to do to its notification. When there was not, the user can still want one later. */
    val isOwed: Boolean,
    /** In seconds. Null when it says nothing, because the app did not look at the place before. */
    val delay: Long?,
)

@Dao
interface AlertDao : RemovedAlertsDao {
    @Query("SELECT * FROM alerts")
    suspend fun alerts(): List<AlertRow>

    @Query("SELECT * FROM alerts WHERE id = :id")
    suspend fun alert(id: String): AlertRow?

    @Query("SELECT * FROM alerts WHERE id = :id")
    fun observe(id: String): Flow<AlertRow?>

    @Query("SELECT alerts.* FROM alerts JOIN alert_matches ON alert_matches.alertId = alerts.id WHERE alert_matches.gridId = :gridId")
    fun observeAt(gridId: String): Flow<List<AlertRow>>

    @Query("SELECT gridId FROM alert_matches WHERE alertId = :alertId")
    fun observePositionsOf(alertId: String): Flow<List<String>>

    @Query("DELETE FROM alerts")
    suspend fun deleteAlerts()

    @Insert
    suspend fun insertAlerts(rows: List<AlertRow>)

    @Upsert
    suspend fun put(row: AlertRow)

    /** Nothing happens when the alert is not there any more, because its place was deleted. */
    @Update
    suspend fun update(row: AlertRow)

    @Query("DELETE FROM alert_matches")
    suspend fun deleteMatches()

    @Insert
    suspend fun insertMatches(rows: List<AlertMatchRow>)

    /** Null until the app has looked for alerts at this place. */
    @Query("SELECT alertZones FROM places WHERE id = :placeId")
    suspend fun zonesOf(placeId: Long): String?

    /** See PlaceRow. */
    @Query("SELECT exactZones FROM places WHERE id = :placeId")
    suspend fun exactZonesOf(placeId: Long): String?

    @Query("UPDATE places SET alertZones = :zones WHERE id = :placeId")
    suspend fun setZones(placeId: Long, zones: String)

    @Query("SELECT * FROM alert_sources WHERE id = :id")
    suspend fun source(id: String): AlertSourceRow?

    @Upsert
    suspend fun put(row: AlertSourceRow)

    @Upsert
    suspend fun upsertMessages(rows: List<AlertMessageRow>)

    /** The user can have deleted the place while its messages were on the way. */
    @Transaction
    suspend fun putMessages(rows: List<AlertMessageRow>) {
        upsertMessages(rows)
        deleteUnused()
    }

    @Query("DELETE FROM alert_messages WHERE cell = :cell AND missingSince <= :before")
    suspend fun deleteMissing(cell: String, before: Long)

    @Query("DELETE FROM alert_messages WHERE cell NOT IN (:cells)")
    suspend fun deleteOtherCells(cells: List<String>)

    @Query("SELECT * FROM alert_countries")
    fun observeCountries(): Flow<List<AlertCountryRow>>

    @Upsert
    suspend fun upsertCountries(rows: List<AlertCountryRow>)

    @Transaction
    suspend fun putCountries(rows: List<AlertCountryRow>) {
        upsertCountries(rows)
        deleteUnused()
    }

    /** What the public alert server has said about parts of the world without a place. Every move of the phone leaves some behind. */
    @Transaction
    suspend fun deleteUnused() {
        deleteOtherCells(positions().map { it.cell }.distinct())
        deleteCountries(countriesWithoutPlace())
    }

    @Insert
    suspend fun insert(row: AlertLogRow): Long

    @Query("SELECT * FROM alert_log WHERE id = :id")
    suspend fun checkWith(id: Long): AlertLogRow?

    @Update
    suspend fun update(row: AlertLogRow)

    @Insert
    suspend fun insertDetections(rows: List<AlertDetectionRow>)

    /** The newest first. */
    @Query("SELECT * FROM alert_log ORDER BY id DESC LIMIT :count")
    fun observeLog(count: Int): Flow<List<AlertLogRow>>

    @Query("SELECT checked_at FROM alert_log WHERE result IN (:results) ORDER BY id DESC LIMIT 1")
    fun observeLastCheckWith(results: List<String>): Flow<Long?>

    /** The newest first. */
    @Query("SELECT * FROM alert_detections ORDER BY id DESC LIMIT :count")
    fun observeDetections(count: Int): Flow<List<AlertDetectionRow>>

    /** The alerts of [observeDetections] that are still known. */
    @Query("SELECT * FROM alerts WHERE id IN (SELECT alertId FROM alert_detections ORDER BY id DESC LIMIT :count)")
    fun observeDetected(count: Int): Flow<List<AlertRow>>

    @Query("SELECT * FROM alert_matches")
    fun observeMatches(): Flow<List<AlertMatchRow>>

    @Query("DELETE FROM alert_log WHERE checked_at < :time")
    suspend fun deleteChecksBefore(time: Long)

    @Query("DELETE FROM alert_detections WHERE detected_at < :time")
    suspend fun deleteDetectionsBefore(time: Long)

    /** The newest first. */
    @Query("SELECT * FROM alert_detections WHERE alertId = :alertId ORDER BY id DESC")
    suspend fun detectionsOf(alertId: String): List<AlertDetectionRow>

    @Query("UPDATE alert_log SET notified_at = :time WHERE notified_at IS NULL AND id IN (:ids)")
    suspend fun setLogNotified(ids: List<Long>, time: Long)

    @Query("UPDATE alert_detections SET notified_at = :time WHERE notified_at IS NULL AND id IN (:ids)")
    suspend fun setDetectionsNotified(ids: List<Long>, time: Long)

    /**
     * What is known about the alerts and what the user still has to be told, in one step. So nothing is lost and nothing is told twice
     * when the app is killed.
     *
     * @param before the places with which this was found out. When there are others now, nothing is saved, because the alerts of a
     *   deleted place are gone, and those of a restored one are back.
     * @param alerts all of them, or null when nothing has changed.
     * @param matches all of them, or null when nothing has changed.
     * @param zones of places that have none yet, by the id of the place.
     * @param check null when no source was asked. Then there are no [detections] either. With an id it is a check that is already in the
     *   log, and more sources have answered since then.
     * @return the id of the check, 0 without one, or null when nothing was saved.
     */
    @Transaction
    suspend fun save(
        before: List<PlacePosition>,
        alerts: List<AlertRow>?,
        matches: List<AlertMatchRow>?,
        zones: Map<Long, String>,
        check: AlertLogRow?,
        detections: List<AlertDetectionRow>,
    ): Long? {
        if (positions() != before) return null
        if (alerts != null) {
            deleteAlerts()
            insertAlerts(alerts)
        }
        if (matches != null) {
            deleteMatches()
            insertMatches(matches)
        }
        zones.forEach { (placeId, text) -> setZones(placeId, text) }
        if (check == null) return 0
        val first = checkWith(check.id)
        val id = first?.id ?: insert(check)
        if (first != null) update(check.copy(detectedAt = first.detectedAt ?: check.detectedAt, notifiedAt = first.notifiedAt))
        insertDetections(detections.map { it.copy(checkId = id) })
        return id
    }

    /**
     * What the user has seen, and when.
     *
     * @param told what the notification has said for the first time.
     */
    @Transaction
    suspend fun confirm(row: AlertRow, told: List<AlertDetectionRow>, time: Long) {
        update(row)
        setLogNotified(told.map { it.checkId }, time)
        setDetectionsNotified(told.map { it.id }, time)
    }

    @Transaction
    suspend fun deleteLogBefore(time: Long) {
        deleteChecksBefore(time)
        deleteDetectionsBefore(time)
    }
}
