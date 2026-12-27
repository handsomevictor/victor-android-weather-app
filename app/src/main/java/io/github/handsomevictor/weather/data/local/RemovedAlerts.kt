package io.github.handsomevictor.weather.data.local

import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.cap.Cell
import io.github.handsomevictor.weather.domain.alerts.AlertKey

/** What the app knew about alerts only because of a place that was deleted. */
data class RemovedAlerts(
    val alerts: List<AlertRow>,
    val matches: List<AlertMatchRow>,
    val messages: List<AlertMessageRow>,
    val countries: List<AlertCountryRow>,
    val detections: List<AlertDetectionRow>,
)

/** Where a place is. */
data class PlacePosition(val id: Long, val gridId: String) {
    /** The cell of [AlertMessageRow]. */
    val cell: String get() = Cell.of(GridPoint.parse(gridId)).id
}

/** The alerts go with a deleted place, in the same step, and come back when the user takes that back. */
interface RemovedAlertsDao {
    @Query("SELECT id, gridId FROM places ORDER BY id")
    suspend fun positions(): List<PlacePosition>

    @Query("SELECT * FROM places WHERE gridId = :gridId")
    suspend fun placesAt(gridId: String): List<PlaceRow>

    @Query("SELECT * FROM alert_matches")
    suspend fun matches(): List<AlertMatchRow>

    @Query("SELECT * FROM alerts WHERE id IN (:ids)")
    suspend fun alertsWith(ids: Collection<String>): List<AlertRow>

    @Query("SELECT * FROM alert_messages WHERE cell = :cell")
    suspend fun messagesIn(cell: String): List<AlertMessageRow>

    @Query("SELECT * FROM alert_countries WHERE code NOT IN (SELECT upper(countryCode) FROM places WHERE countryCode IS NOT NULL)")
    suspend fun countriesWithoutPlace(): List<AlertCountryRow>

    @Query("SELECT * FROM alert_detections WHERE instr(alertId, :part) > 0")
    suspend fun detectionsWith(part: String): List<AlertDetectionRow>

    @Delete
    suspend fun deleteAlerts(rows: List<AlertRow>)

    @Delete
    suspend fun deleteMatches(rows: List<AlertMatchRow>)

    @Delete
    suspend fun deleteMessages(rows: List<AlertMessageRow>)

    @Delete
    suspend fun deleteCountries(rows: List<AlertCountryRow>)

    @Delete
    suspend fun deleteDetections(rows: List<AlertDetectionRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingAlerts(rows: List<AlertRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingMatches(rows: List<AlertMatchRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingMessages(rows: List<AlertMessageRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingCountries(rows: List<AlertCountryRow>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissingDetections(rows: List<AlertDetectionRow>)

    /** To be called when [place] is not in its table any more. What also concerns another place stays. */
    @Transaction
    suspend fun removeAlertsOf(place: PlacePosition): RemovedAlerts {
        val others = positions()
        val matches = matches().goingWith(place, stillThere = placesAt(place.gridId))
        deleteMatches(matches)
        val removed = RemovedAlerts(
            alerts = alertsWith(matches.map { it.alertId }.toSet() - matches().map { it.alertId }.toSet()),
            matches = matches,
            messages = if (others.any { it.cell == place.cell }) emptyList() else messagesIn(place.cell),
            countries = countriesWithoutPlace(),
            // Those in a public area stay. They do not name the place, and the diagnostics measure with them how late alerts are.
            detections = detectionsWith(place.inIds),
        )
        deleteAlerts(removed.alerts)
        deleteMessages(removed.messages)
        deleteCountries(removed.countries)
        deleteDetections(removed.detections)
        return removed
    }

    @Transaction
    suspend fun restoreAlerts(removed: RemovedAlerts) {
        insertMissingAlerts(removed.alerts.map { it.restored() })
        insertMissingMatches(removed.matches)
        insertMissingMessages(removed.messages)
        insertMissingCountries(removed.countries)
        insertMissingDetections(removed.detections)
    }
}

/** In the id of an alert that has no other area than this place, see [AlertKey.id]. */
private val PlacePosition.inIds: String get() = "|${AlertKey.areaAround(id)}|"

/**
 * The matches that nobody needs without [place]. An alert goes with them when it has no other one.
 *
 * @param stillThere other places at the same grid point. They keep their alerts, and one in another French department has others.
 */
internal fun Collection<AlertMatchRow>.goingWith(place: PlacePosition, stillThere: List<PlaceRow>): List<AlertMatchRow> =
    if (stillThere.isEmpty()) {
        filter { it.gridId == place.gridId || place.inIds in it.alertId }
    } else {
        filter { match -> match.gridId == place.gridId && stillThere.none { it.canHave(match.alertId) } }
    }

/** Yes, unless its zones say no. [PlaceRow.alertZones] has them at its end, see PlaceZones. */
private fun PlaceRow.canHave(alertId: String): Boolean =
    isAlertFor(codesIn((exactZones ?: alertZones?.substringAfter(": ")).orEmpty()), alertId)

/** Its notification went away with the place. So it has to be put right once more, and everything else is as it was. */
internal fun AlertRow.restored(): AlertRow = copy(isUnconfirmed = true)
