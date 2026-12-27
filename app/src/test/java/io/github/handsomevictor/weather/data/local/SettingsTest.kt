package io.github.handsomevictor.weather.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.WindUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SettingsTest {
    @TempDir
    lateinit var folder: File

    private val file get() = File(folder, "settings.preferences_pb")

    /** One run of the app: the file is opened, used and closed. */
    private fun run(use: suspend (DataStore<Preferences>, Settings) -> Unit) = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(defaultsWhenDamaged, scope = CoroutineScope(Dispatchers.IO + job)) { file }
        use(store, Settings(store))
        job.cancelAndJoin()
    }

    @Test
    fun `everything is metric until the user chooses something else`() = run { _, settings ->
        assertEquals(Units(TemperatureUnit.Celsius, WindUnit.KilometersPerHour, PrecipitationUnit.Millimeters), settings.units.first())
    }

    @Test
    fun `every unit is chosen on its own and is still there after a new start`() {
        run { _, settings ->
            settings.setTemperatureUnit(TemperatureUnit.Fahrenheit)
            assertEquals(Units(temperature = TemperatureUnit.Fahrenheit), settings.units.first())
            settings.setWindUnit(WindUnit.MetersPerSecond)
            assertEquals(Units(TemperatureUnit.Fahrenheit, WindUnit.MetersPerSecond), settings.units.first())
            settings.setPrecipitationUnit(PrecipitationUnit.Inches)
        }
        run { _, settings ->
            assertEquals(Units(TemperatureUnit.Fahrenheit, WindUnit.MetersPerSecond, PrecipitationUnit.Inches), settings.units.first())
            settings.setTemperatureUnit(TemperatureUnit.Celsius)
        }
        run { _, settings ->
            assertEquals(Units(TemperatureUnit.Celsius, WindUnit.MetersPerSecond, PrecipitationUnit.Inches), settings.units.first())
        }
    }

    @Test
    fun `a choice of a newer version counts as no choice`() = run { store, settings ->
        store.edit { it[stringPreferencesKey("temperatureUnit")] = "Kelvin" }
        assertEquals(Units(), settings.units.first())
    }

    @Test
    fun `the font size is still chosen after a new start`() {
        run { _, settings ->
            assertEquals(FontSize.Standard, settings.fontSize.first())
            settings.setFontSize(FontSize.VeryLarge)
        }
        run { store, settings ->
            assertEquals(FontSize.VeryLarge, settings.fontSize.first())
            store.edit { it[stringPreferencesKey("fontSize")] = "Gigantic" }
            assertEquals(FontSize.Standard, settings.fontSize.first())
        }
    }

    @Test
    fun `a damaged file does not stop the app`() {
        file.writeBytes(ByteArray(50) { -1 })
        run { _, settings ->
            assertEquals(Units(), settings.units.first())
            settings.setWindUnit(WindUnit.MilesPerHour)
        }
        run { _, settings -> assertEquals(Units(wind = WindUnit.MilesPerHour), settings.units.first()) }
    }
}
