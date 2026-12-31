package io.github.handsomevictor.weather.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.handsomevictor.weather.data.repo.FailureReason
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant

/** What the user has chosen for the globe. */
class GlobeSettings(private val store: DataStore<Preferences>) {
    /** Can be switched off, because countries do not agree on some of their borders. Those are dashed. */
    val showsBorders: Flow<Boolean> = store.data.map { it[SHOWS_BORDERS] ?: true }.distinctUntilChanged()

    suspend fun setShowsBorders(on: Boolean) {
        store.edit { it[SHOWS_BORDERS] = on }
    }

    /** Whether the page of the globe looks for a new forecast when it appears. Otherwise it only does that when the user asks for it. */
    val updatesItself: Flow<Boolean> = store.data.map { it[UPDATES_ITSELF] ?: true }.distinctUntilChanged()

    suspend fun setUpdatesItself(on: Boolean) {
        store.edit { it[UPDATES_ITSELF] = on }
    }

    /** Whether the page of the globe loads all pictures when it appears, also on mobile data. */
    val loadsAll: Flow<Boolean> = store.data.map { it[LOADS_ALL] ?: false }.distinctUntilChanged()

    suspend fun setLoadsAll(on: Boolean) {
        store.edit { it[LOADS_ALL] = on }
    }

    /** When nobody had an answer for the last question about a new forecast, and why. Null when somebody had one. */
    suspend fun lastProblem(): Pair<Instant, FailureReason>? {
        val (time, reason) = store.data.first()[LAST_PROBLEM]?.split(' ')?.takeIf { it.size == 2 } ?: return null
        return Instant.ofEpochSecond(time.toLongOrNull() ?: return null) to (FailureReason.entries.firstOrNull { it.name == reason } ?: return null)
    }

    suspend fun setLastProblem(problem: Pair<Instant, FailureReason>?) {
        store.edit { all -> if (problem == null) all.remove(LAST_PROBLEM) else all[LAST_PROBLEM] = problem.let { (time, reason) -> "${time.epochSecond} ${reason.name}" } }
    }

    /** Another address for the pictures, only for debug builds. */
    val debugAddress: Flow<String?> = store.data.map { it[DEBUG_ADDRESS] }.distinctUntilChanged()

    suspend fun setDebugAddress(address: String?) {
        store.edit { if (address == null) it.remove(DEBUG_ADDRESS) else it[DEBUG_ADDRESS] = address }
    }

    private companion object {
        val SHOWS_BORDERS = booleanPreferencesKey("globeShowsBorders")
        val UPDATES_ITSELF = booleanPreferencesKey("globeUpdatesItself")
        val LOADS_ALL = booleanPreferencesKey("globeLoadsAll")
        val LAST_PROBLEM = stringPreferencesKey("globeLastProblem")
        val DEBUG_ADDRESS = stringPreferencesKey("globeDebugAddress")
    }
}
