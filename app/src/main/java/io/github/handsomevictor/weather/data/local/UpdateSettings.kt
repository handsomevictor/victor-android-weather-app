package io.github.handsomevictor.weather.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.handsomevictor.weather.domain.update.Release
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.Instant

/** The last time when the list of releases was read. */
data class UpdateCheck(val time: Instant, val newest: Release?)

/** What the user has chosen about updates, and what the app knows about them. */
class UpdateSettings(private val store: DataStore<Preferences>, private val json: Json) {
    val checksAutomatically: Flow<Boolean> = store.data.map { it[AUTOMATIC] ?: true }.distinctUntilChanged()

    /** Null when it never worked. */
    val lastCheck: Flow<UpdateCheck?> = store.data.map { saved ->
        saved[CHECKED_AT]?.let { UpdateCheck(Instant.ofEpochSecond(it), saved[NEWEST]?.let(::release)) }
    }.distinctUntilChanged()

    suspend fun setChecksAutomatically(on: Boolean) {
        store.edit { it[AUTOMATIC] = on }
    }

    suspend fun setLastCheck(check: UpdateCheck) {
        store.edit {
            it[CHECKED_AT] = check.time.epochSecond
            if (check.newest == null) it -= NEWEST else it[NEWEST] = json.encodeToString(check.newest)
        }
    }

    /** An earlier version of the app may have written it in another form. The next check brings it back. */
    private fun release(text: String): Release? = try {
        json.decodeFromString<Release>(text)
    } catch (_: SerializationException) {
        null
    }

    private companion object {
        val AUTOMATIC = booleanPreferencesKey("updatesAutomatic")
        val CHECKED_AT = longPreferencesKey("updatesCheckedAt")
        val NEWEST = stringPreferencesKey("updatesNewest")
    }
}
