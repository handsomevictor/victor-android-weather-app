package io.github.handsomevictor.weather.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.ProviderException
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SecretStoreTest {
    @TempDir
    lateinit var folder: File

    /** Makes keys like the phone does, but without its secure part. */
    private class MemoryKeys : EncryptionKeys {
        var key: SecretKey? = null
        var works = true
        override fun existing() = key
        override fun create(): SecretKey =
            if (works) KeyGenerator.getInstance("AES").generateKey().also { key = it } else throw ProviderException()
    }

    private val keys = MemoryKeys()
    private var job = Job()

    /** Long enough to look for it in the file. */
    private val text = "k".repeat(40)
    private val file get() = File(folder, "secret.preferences_pb")

    private fun open() = SecretStore(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }, keys, Dispatchers.Unconfined,
    )

    /** As after a restart of the app. */
    private suspend fun openAgain(): SecretStore {
        job.cancelAndJoin()
        job = Job()
        return open()
    }

    @AfterEach
    fun close() = job.cancel()

    @Test
    fun `what was saved can be read again, also after a restart`() = runBlocking {
        val store = open()
        assertEquals(SavedSecret.None, store.saved.first())
        assertNull(store.get())
        assertTrue(store.set(text))
        assertEquals(SavedSecret.Readable, store.saved.first())
        assertEquals(text, store.get())
        assertEquals(text, openAgain().get())
    }

    @Test
    fun `the file does not contain it`() = runBlocking {
        open().set(text)
        val content = file.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue(content.length > text.length)
        for (readable in listOf(text, Base64.getEncoder().encodeToString(text.toByteArray())).map { it.take(8) }) {
            assertFalse(readable in content, content)
        }
    }

    @Test
    fun `it never looks the same twice`() = runBlocking {
        val store = open()
        val files = List(2) { store.set(text); file.readBytes().toList() }
        assertNotEquals(files[0], files[1])
    }

    @Test
    fun `deleting removes it from the file`() = runBlocking {
        val store = open()
        store.set(text)
        store.delete()
        assertEquals(SavedSecret.None, store.saved.first())
        assertNull(store.get())
        assertTrue(file.length() < 10)
    }

    @Test
    fun `a phone that has lost its key says so and takes a new text`() = runBlocking {
        val store = open()
        store.set(text)
        keys.key = null
        assertNull(store.get())
        assertEquals(SavedSecret.Unreadable, openAgain().saved.first())
        val again = openAgain()
        assertTrue(again.set("k"))
        assertEquals(SavedSecret.Readable, again.saved.first())
        assertEquals("k", again.get())
    }

    @Test
    fun `when the phone cannot encrypt, the old text stays`() = runBlocking {
        val store = open()
        store.set(text)
        val key = keys.key
        keys.works = false
        keys.key = null
        assertFalse(store.set("k"))
        keys.key = key
        assertEquals(text, store.get())
    }
}
