package io.github.handsomevictor.weather.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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

class GlobeSettingsTest {
    @TempDir
    lateinit var folder: File

    /** One run of the app: the file is opened, used and closed. */
    private fun run(use: suspend (GlobeSettings) -> Unit) = runBlocking {
        val job = Job()
        val file = File(folder, "settings.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        use(GlobeSettings(store))
        job.cancelAndJoin()
    }

    @Test
    fun `there are no borders until the user wants them, and they are still there after a new start`() {
        run {
            assertEquals(false, it.showsBorders.first())
            it.setShowsBorders(true)
        }
        run {
            assertEquals(true, it.showsBorders.first())
            it.setShowsBorders(false)
        }
        run { assertEquals(false, it.showsBorders.first()) }
    }

    @Test
    fun `the globe updates itself until the user switches that off`() {
        run {
            assertEquals(true, it.updatesItself.first())
            it.setUpdatesItself(false)
        }
        run { assertEquals(false, it.updatesItself.first()) }
    }

    @Test
    fun `a debug build can forget its other address`() {
        run {
            assertEquals(null, it.debugAddress.first())
            it.setDebugAddress("http://10.0.2.2:8765/")
        }
        run {
            assertEquals("http://10.0.2.2:8765/", it.debugAddress.first())
            it.setDebugAddress(null)
            assertEquals(null, it.debugAddress.first())
        }
    }
}
