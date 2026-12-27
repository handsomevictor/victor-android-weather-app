package io.github.handsomevictor.weather.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Duration

/** How often the app looks for alerts. WorkManager allows nothing below 15 minutes. */
enum class CheckInterval(val duration: Duration) {
    Minutes15(Duration.ofMinutes(15)),
    Minutes30(Duration.ofMinutes(30)),
    Minutes60(Duration.ofMinutes(60)),
}

/** What the user has chosen about notifications of alerts. */
data class AlertChoices(
    /** Off until the user switches it on, because Android then asks for the permission. */
    val isOn: Boolean = false,
    /** The ids of the places without notifications. A new place has them. */
    val mutedPlaces: Set<Long> = emptySet(),
    /** There are notifications from this level on. The app shows the lower ones too. */
    val minimumLevel: AlertLevel = AlertLevel.Orange,
    val interval: CheckInterval = CheckInterval.Minutes30,
) {
    fun isOnFor(place: Place): Boolean = isOnFor(place.id)

    fun isOnFor(placeId: Long): Boolean = isOn && placeId !in mutedPlaces
}

/** Keeps [AlertChoices]. After a change, run a check with [CheckReason.PlacesChanged]: it also removes notifications. */
class AlertSettings(private val store: DataStore<Preferences>) {
    val choices: Flow<AlertChoices> = store.data.map { saved ->
        val default = AlertChoices()
        AlertChoices(
            isOn = saved[IS_ON] ?: default.isOn,
            mutedPlaces = saved[MUTED].orEmpty().mapNotNull(String::toLongOrNull).toSet(),
            minimumLevel = AlertLevel.entries.firstOrNull { it.name == saved[MINIMUM_LEVEL] } ?: default.minimumLevel,
            interval = CheckInterval.entries.firstOrNull { it.name == saved[INTERVAL] } ?: default.interval,
        )
    }.distinctUntilChanged()

    suspend fun setOn(on: Boolean) {
        store.edit { it[IS_ON] = on }
    }

    suspend fun setOn(place: Place, on: Boolean) {
        val id = place.id.toString()
        store.edit { it[MUTED] = if (on) it[MUTED].orEmpty() - id else it[MUTED].orEmpty() + id }
    }

    suspend fun setMinimumLevel(level: AlertLevel) {
        store.edit { it[MINIMUM_LEVEL] = level.name }
    }

    suspend fun setInterval(interval: CheckInterval) {
        store.edit { it[INTERVAL] = interval.name }
    }

    private companion object {
        val IS_ON = booleanPreferencesKey("alerts.isOn")
        val MUTED = stringSetPreferencesKey("alerts.mutedPlaces")
        val MINIMUM_LEVEL = stringPreferencesKey("alerts.minimumLevel")
        val INTERVAL = stringPreferencesKey("alerts.interval")
    }
}
