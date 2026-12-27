package io.github.handsomevictor.weather.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** One key of the user serves both, but each needs its own subscription. */
enum class MeteoFranceApi { Vigilance, Observations }

/** Why Météo-France does not accept the key. */
enum class KeyRefusal(val status: Int) {
    /** Wrong or expired: make a new key. */
    Invalid(401),

    /** The key does not include this API: subscribe to it, then make a new key. */
    NotSubscribed(403),
}

/**
 * Remembers which API has refused the key, so that the app does not ask again and again. This also survives a restart. It has
 * nothing to do with the key itself, which is never saved here.
 */
class MeteoFranceAccess(private val store: DataStore<Preferences>) {
    val refusals: Flow<Map<MeteoFranceApi, KeyRefusal>> = store.data.map { saved ->
        buildMap {
            for (api in MeteoFranceApi.entries) {
                KeyRefusal.entries.firstOrNull { it.name == saved[api.setting] }?.let { put(api, it) }
            }
        }
    }.distinctUntilChanged()

    suspend fun mayAsk(api: MeteoFranceApi): Boolean = api !in refusals.first()

    /** @return true when [status] means that the key was refused. Every other status is ignored. */
    suspend fun refused(api: MeteoFranceApi, status: Int): Boolean {
        val refusal = KeyRefusal.entries.firstOrNull { it.status == status } ?: return false
        store.edit { it[api.setting] = refusal.name }
        return true
    }

    /** The key was saved, deleted, or tested with success. */
    suspend fun reset() {
        store.edit { saved -> MeteoFranceApi.entries.forEach { saved.remove(it.setting) } }
    }

    private val MeteoFranceApi.setting get() = stringPreferencesKey("meteoFrance.refused.$name")
}
