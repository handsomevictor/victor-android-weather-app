package io.github.handsomevictor.weather.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the user has chosen for the globe. */
class GlobeSettings(private val store: DataStore<Preferences>) {
    /** Off until the user wants them, because countries do not agree on some of their borders. */
    val showsBorders: Flow<Boolean> = store.data.map { it[SHOWS_BORDERS] ?: false }.distinctUntilChanged()

    suspend fun setShowsBorders(on: Boolean) {
        store.edit { it[SHOWS_BORDERS] = on }
    }

    /** Another address for the pictures, only for debug builds. */
    val debugAddress: Flow<String?> = store.data.map { it[DEBUG_ADDRESS] }.distinctUntilChanged()

    suspend fun setDebugAddress(address: String?) {
        store.edit { if (address == null) it.remove(DEBUG_ADDRESS) else it[DEBUG_ADDRESS] = address }
    }

    private companion object {
        val SHOWS_BORDERS = booleanPreferencesKey("globeShowsBorders")
        val DEBUG_ADDRESS = stringPreferencesKey("globeDebugAddress")
    }
}
