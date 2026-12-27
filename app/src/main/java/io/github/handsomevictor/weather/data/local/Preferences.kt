package io.github.handsomevictor.weather.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.ThemeChoice
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import io.github.handsomevictor.weather.data.remote.LimiterState
import io.github.handsomevictor.weather.data.remote.LimiterStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking

val Context.limits: DataStore<Preferences> by preferencesDataStore("limits")

/** Keeps the request counts of one source. */
class DataStoreLimiterStore(private val store: DataStore<Preferences>, source: String) : LimiterStore {
    private val day = longPreferencesKey("$source.day")
    private val requests = intPreferencesKey("$source.requests")
    private val pausedUntil = longPreferencesKey("$source.pausedUntil")
    private val recentStarts = stringPreferencesKey("$source.recentStarts")

    override suspend fun load(): LimiterState = store.data.first().let {
        LimiterState(
            day = it[day] ?: 0,
            requestsToday = it[requests] ?: 0,
            pausedUntil = it[pausedUntil] ?: 0,
            recentStarts = it[recentStarts].orEmpty().split(',').mapNotNull(String::toLongOrNull),
        )
    }

    override suspend fun save(state: LimiterState) {
        store.edit {
            it[day] = state.day
            it[requests] = state.requestsToday
            it[pausedUntil] = state.pausedUntil
            it[recentStarts] = state.recentStarts.joinToString(",")
        }
    }
}

/** The app reads the settings before its first frame. A damaged file must not keep it from starting. */
internal val defaultsWhenDamaged = ReplaceFileCorruptionHandler { emptyPreferences() }

val Context.settings: DataStore<Preferences> by preferencesDataStore("settings", corruptionHandler = defaultsWhenDamaged)

/**
 * A state that has the saved value from the beginning, so that a switch never moves by itself when its page opens.
 * It does not wait for the disk, because the app has read the file for its first frame.
 */
fun <T> Flow<T>.stateNow(scope: CoroutineScope): StateFlow<T> =
    stateIn(scope, SharingStarted.WhileSubscribed(5_000), runBlocking { first() })

/** What the user has chosen. */
class Settings(private val store: DataStore<Preferences>) {
    /** Everything is saved in metric units. This is only how it is shown. */
    val units: Flow<Units> = store.data.map {
        Units(
            temperature = it.choice(TEMPERATURE_UNIT, TemperatureUnit.Celsius),
            wind = it.choice(WIND_UNIT, WindUnit.KilometersPerHour),
            precipitation = it.choice(PRECIPITATION_UNIT, PrecipitationUnit.Millimeters),
        )
    }.distinctUntilChanged()

    suspend fun setTemperatureUnit(unit: TemperatureUnit) = choose(TEMPERATURE_UNIT, unit)
    suspend fun setWindUnit(unit: WindUnit) = choose(WIND_UNIT, unit)
    suspend fun setPrecipitationUnit(unit: PrecipitationUnit) = choose(PRECIPITATION_UNIT, unit)

    /** What the settings show. Android itself remembers it for the colours, see [ThemeChoice]. */
    val theme: Flow<ThemeChoice> = store.data.map { it.choice(THEME, ThemeChoice.System) }.distinctUntilChanged()

    suspend fun setTheme(theme: ThemeChoice) = choose(THEME, theme)

    /** On top of the font size of the phone. */
    val fontSize: Flow<FontSize> = store.data.map { it.choice(FONT_SIZE, FontSize.Standard) }.distinctUntilChanged()

    suspend fun setFontSize(size: FontSize) = choose(FONT_SIZE, size)

    /** Colours that Android makes from the wallpaper, for the widgets. */
    val systemWidgetColors: Flow<Boolean> = store.data.map { it[SYSTEM_WIDGET_COLORS] ?: false }.distinctUntilChanged()

    suspend fun setSystemWidgetColors(on: Boolean) {
        store.edit { it[SYSTEM_WIDGET_COLORS] = on }
    }

    /** The moving sky behind the weather. */
    val showsSky: Flow<Boolean> = store.data.map { it[SHOWS_SKY] ?: true }.distinctUntilChanged()

    suspend fun setShowsSky(on: Boolean) {
        store.edit { it[SHOWS_SKY] = on }
    }

    /** How often the widgets get new weather. WidgetSchedule plans it. */
    val widgetInterval: Flow<RefreshInterval> = store.data.map { it.choice(WIDGET_INTERVAL, RefreshInterval.HalfHour) }.distinctUntilChanged()

    suspend fun setWidgetInterval(interval: RefreshInterval) = choose(WIDGET_INTERVAL, interval)

    /** For which version, language and unit the previews in the list of widgets were made. */
    suspend fun widgetPreviews(): String? = store.data.first()[WIDGET_PREVIEWS]

    suspend fun setWidgetPreviews(value: String) {
        store.edit { it[WIDGET_PREVIEWS] = value }
    }

    private suspend fun choose(key: Preferences.Key<String>, value: Enum<*>) {
        store.edit { it[key] = value.name }
    }

    /** The default also stands for a choice that this version of the app does not know. */
    private inline fun <reified T : Enum<T>> Preferences.choice(key: Preferences.Key<String>, default: T): T =
        enumValues<T>().firstOrNull { it.name == this[key] } ?: default

    private companion object {
        val TEMPERATURE_UNIT = stringPreferencesKey("temperatureUnit")
        val WIND_UNIT = stringPreferencesKey("windUnit")
        val PRECIPITATION_UNIT = stringPreferencesKey("precipitationUnit")
        val THEME = stringPreferencesKey("theme")
        val SHOWS_SKY = booleanPreferencesKey("showsSky")
        val FONT_SIZE = stringPreferencesKey("fontSize")
        val SYSTEM_WIDGET_COLORS = booleanPreferencesKey("systemWidgetColors")
        val WIDGET_INTERVAL = stringPreferencesKey("widgetInterval")
        val WIDGET_PREVIEWS = stringPreferencesKey("widgetPreviews")
    }
}
