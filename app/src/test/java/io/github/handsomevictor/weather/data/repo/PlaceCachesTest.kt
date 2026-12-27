package io.github.handsomevictor.weather.data.repo

import androidx.room3.useWriterConnection
import io.github.handsomevictor.weather.data.remote.cap.Cell
import io.github.handsomevictor.weather.data.remote.openmeteo.ForecastDetail
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/**
 * Everything that is saved for a place goes with it. This looks at every table that the database has, so a new one with a place in it
 * cannot be forgotten: either [PlaceRepository.remove] deletes its rows, or it is in [OTHERS] with a reason.
 */
@RunWith(RobolectricTestRunner::class)
class PlaceCachesTest : RepositoryTestBase() {
    private suspend fun query(sql: String): List<String> = database.useWriterConnection { connection ->
        connection.usePrepared(sql) { row -> buildList { while (row.step()) add(row.getText(0)) } }
    }

    private suspend fun execute(sql: String) = query(sql).let {}

    private suspend fun tables() = query("SELECT name FROM sqlite_master WHERE type = 'table'")
        .filterNot { it.startsWith("sqlite_") || it == "android_metadata" || it == "room_master_table" }

    /** What a column says about a place. Null when it says nothing. */
    private fun Place.valueIn(table: String, column: String): Any? = when {
        column == "gridId" -> point.id
        column == "cell" -> Cell.of(point).id
        column == "code" -> countryCode
        column == "alertId" || table == "alerts" && column == "id" -> AlertKey("office", AlertKey.areaAround(id), Phenomenon.Wind).id
        else -> null
    }

    /** A row in which only the place means something. */
    private suspend fun insertRow(table: String, place: Place) {
        val columns = query("SELECT name FROM pragma_table_info('$table')")
        val values = columns.map { place.valueIn(table, it) }
        if (values.all { it == null }) fail("$table says nothing about a place. Say in this test what happens to it after a deletion.")
        val row = columns.zip(values) { column, value -> value ?: if (column == "id") place.id else 1 }
        execute("INSERT INTO $table (${columns.joinToString()}) VALUES (${row.joinToString { "'$it'" }})")
    }

    /** All rows of the tables. */
    private suspend fun rowsOf(tables: Collection<String>): Map<String, List<String>> = tables.associateWith { table ->
        val columns = query("SELECT name FROM pragma_table_info('$table')")
        query("SELECT ${columns.joinToString(" || ' ' || ") { "quote($it)" }} FROM $table").sorted()
    }

    private suspend fun add(name: String): Place {
        val id = (places.add(finder.known(name, Locale.ENGLISH).first()) as AddResult.Added).id
        return places.all.first().single { it.id == id }
    }

    @Test
    fun `nothing in any table stays from a deleted place, and everything comes back with it`() = test {
        val caches = tables() - OTHERS.keys
        assertTrue("the test sees the tables", caches.containsAll(listOf("forecast", "observations", "history_daily", "alerts")))
        assertEquals("tables that are gone", emptySet<String>(), OTHERS.keys - tables().toSet())
        val london = add("London")
        caches.forEach { insertRow(it, london) }
        val without = rowsOf(caches + "places")
        val tokyo = add("Tokyo")
        caches.forEach { insertRow(it, tokyo) }
        val with = rowsOf(caches + "places")
        for (table in with.keys) assertEquals(table, 2, with.getValue(table).size)

        val removed = places.remove(tokyo.id)!!
        assertEquals(without, rowsOf(caches + "places"))
        places.restore(removed)
        assertEquals(with, rowsOf(caches + "places"))
    }

    @Test
    fun `the trend of a deleted place comes back with it, but not by itself`() = test {
        answers["/v1/seasonal"] = MockResponse(body = fixture("openmeteo/seasonal.json"))
        val trends = TrendRepository(database.seasonal(), http, server.url("/"), testJson, clock, Dispatchers.Default)
        val (id, tokyo) = add("Tokyo").let { it.id to it.point }
        weather.refresh(places.all.first().single(), ForecastDetail.Full)
        trends.refresh(tokyo)
        val trend = trends.trend(tokyo).first()!!

        val removed = places.remove(id)!!
        // The page was still open, and its trend was on the way.
        assertEquals(RefreshResult.Updated, trends.refresh(tokyo))
        assertEquals(emptyList<String>(), query("SELECT gridId FROM seasonal"))

        places.restore(removed)
        assertEquals(trend, trends.trend(tokyo).first())
    }

    private companion object {
        /** The tables that do not follow the saved places, and why. */
        val OTHERS = mapOf(
            "places" to "the places themselves",
            "stations" to "all weather stations of France, for every place",
            "geocode_cache" to "answers to a text that was typed, for 30 days",
            "refresh_log" to "the refreshes of the widgets, without a place",
            "globe_manifest" to "the pictures of the whole globe",
            "climate_places" to "places whose climate the user has looked at. They are not the saved ones, and the newest 20 stay",
            "alert_sources" to "answers of a source for the whole country",
            "alert_log" to "checks, without a place",
        )
    }
}
