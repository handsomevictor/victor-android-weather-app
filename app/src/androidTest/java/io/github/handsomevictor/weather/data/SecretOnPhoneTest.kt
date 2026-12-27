package io.github.handsomevictor.weather.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.data.local.KeystoreKeys
import io.github.handsomevictor.weather.data.local.SavedSecret
import io.github.handsomevictor.weather.data.local.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

/** With the real key store of a phone. The file and the name are its own, so a saved key of the app stays. */
@RunWith(AndroidJUnit4::class)
class SecretOnPhoneTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file = File(context.noBackupFilesDir, "test.preferences_pb")
    private val store = SecretStore(PreferenceDataStoreFactory.create(scope = scope) { file }, KeystoreKeys(NAME), Dispatchers.IO)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @After
    fun cleanUp() {
        scope.cancel()
        file.delete()
        keyStore.deleteEntry(NAME)
    }

    @Test
    fun thePhoneKeepsTheKeyThatOpensTheText() = runBlocking {
        // As long as a real one, and made here.
        val text = "k".repeat(2_000)
        assertTrue(store.set(text))
        assertEquals(text, store.get())
        assertEquals(SavedSecret.Readable, store.saved.first())
        assertFalse("k".repeat(8) in file.readBytes().toString(Charsets.ISO_8859_1))
        // Nobody can take the key out of the phone.
        assertNull(keyStore.getKey(NAME, null).encoded)
    }

    @Test
    fun withoutTheKeyOfThePhoneTheTextIsLost() = runBlocking {
        store.set("k")
        keyStore.deleteEntry(NAME)
        assertNull(store.get())
        assertTrue(store.set("k"))
        assertEquals("k", store.get())
    }

    private companion object {
        const val NAME = "test"
    }
}
