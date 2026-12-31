package io.github.handsomevictor.weather.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.di.DataModule
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** What an older version of the app has saved is still there after an update. */
@RunWith(RobolectricTestRunner::class)
class DatabaseUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun schema(version: Int) =
        JSONObject(File("schemas/io.github.handsomevictor.weather.data.local.WeatherDatabase/$version.json").readText()).getJSONObject("database")

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

    /** The file as version 0.1.1 has made it. */
    private fun oldFile(fill: (SQLiteDatabase) -> Unit) {
        val file = context.getDatabasePath("weather.db").also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val schema = schema(1)
            for (table in schema.getJSONArray("entities").objects()) {
                fun create(sql: String) = old.execSQL(sql.replace("\${TABLE_NAME}", table.getString("tableName")))
                create(table.getString("createSql"))
                table.optJSONArray("indices")?.objects()?.forEach { create(it.getString("createSql")) }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) old.execSQL(setup.getString(index))
            fill(old)
            old.version = 1
        }
    }

    @Test
    fun `the name of the current location is looked for once more, and everything else stays`() = runBlocking {
        oldFile { old ->
            fun place(id: Int, isHere: Int, name: String, point: String) = old.execSQL(
                "INSERT INTO places (id, isCurrentLocation, name, region, country, countryCode, timezone, gridId, sortOrder, updatedAt, language, alertZones) " +
                    "VALUES ($id, $isHere, '$name', 'Region', 'Country', 'FR', 'Europe/Paris', '$point', $id, 5, 'en', '75')",
            )
            // The position of Lyon with the name of Paris.
            place(1, 1, "Paris", "45.76,4.84")
            place(2, 0, "Versailles", "48.80,2.12")
        }
        val database = DataModule.database(context)
        try {
            val (here, saved) = listOf(1L, 2L).map { id -> database.savedPlaces().all().plus(listOfNotNull(database.places().currentLocation())).single { it.id == id } }
            assertEquals(PlaceRow(1, true, "", null, null, "FR", "Europe/Paris", "45.76,4.84", 1, 5, "", alertZones = "75"), here)
            assertEquals(PlaceRow(2, false, "Versailles", "Region", "Country", "FR", "Europe/Paris", "48.80,2.12", 2, 5, "en", alertZones = "75"), saved)
        } finally {
            database.close()
        }
    }

    @Test
    fun `the tables are the same as before`() {
        fun tables(version: Int) = schema(version).getJSONArray("entities").toString()
        assertEquals(tables(1), tables(2))
    }
}
