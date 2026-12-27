package io.github.handsomevictor.weather.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What a page may know about the saved text without seeing it. */
enum class SavedSecret {
    None,
    Readable,

    /** Something is saved, but this phone has lost the key that opens it. */
    Unreadable,
}

/**
 * One text that only this app on this phone can read. It is encrypted, never written to a log, and its
 * file is in the folder that Android leaves out of every backup.
 */
class SecretStore(
    private val store: DataStore<Preferences>,
    private val keys: EncryptionKeys,
    private val dispatcher: CoroutineDispatcher,
) {
    val saved: Flow<SavedSecret> = store.data.map { it[SECRET] }.distinctUntilChanged().map { sealed ->
        when {
            sealed == null -> SavedSecret.None
            open(sealed) == null -> SavedSecret.Unreadable
            else -> SavedSecret.Readable
        }
    }.flowOn(dispatcher)

    /** Null when there is none, and also when it cannot be read any more. */
    suspend fun get(): String? = withContext(dispatcher) { store.data.first()[SECRET]?.let(::open) }

    /** @return false when the phone could not encrypt or save it. Then the text that was saved before stays. */
    suspend fun set(text: String): Boolean = withContext(dispatcher) {
        try {
            val sealed = seal(text)
            store.edit { it[SECRET] = sealed }
            true
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: ProviderException) {
            false
        } catch (_: IOException) {
            false
        }
    }

    suspend fun delete() {
        withContext(dispatcher) { store.edit { it.remove(SECRET) } }
    }

    private fun seal(text: String): String = try {
        seal(text, keys.existing() ?: keys.create())
    } catch (_: GeneralSecurityException) {
        // The old one is broken. What it has encrypted is lost anyway.
        seal(text, keys.create())
    } catch (_: ProviderException) {
        seal(text, keys.create())
    }

    private fun seal(text: String, key: SecretKey): String {
        // The phone chooses a new start value every time.
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        val content = cipher.doFinal(text.toByteArray())
        return listOf(cipher.iv, content).joinToString(SEPARATOR) { Base64.getEncoder().encodeToString(it) }
    }

    private fun open(sealed: String): String? = try {
        val (iv, content) = sealed.split(SEPARATOR).map { Base64.getDecoder().decode(it) }
        keys.existing()?.let { key ->
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
            String(cipher.doFinal(content))
        }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IOException) {
        null
    }

    companion object {
        /** Not with the other settings: this folder is never part of a backup. */
        fun file(context: Context) = File(context.noBackupFilesDir, "secret.preferences_pb")

        /** At most one for each file, otherwise DataStore refuses to work. */
        fun open(context: Context, dispatcher: CoroutineDispatcher) = SecretStore(
            PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { file(context) },
            KeystoreKeys("secret"),
            dispatcher,
        )

        private val SECRET = stringPreferencesKey("secret")
        private const val SEPARATOR = "."
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}

/** Where the key that encrypts comes from. */
interface EncryptionKeys {
    fun existing(): SecretKey?
    fun create(): SecretKey
}

/** Keys that the phone makes and keeps. Their bytes never leave its secure part, not even into this app. */
class KeystoreKeys(private val name: String) : EncryptionKeys {
    override fun existing(): SecretKey? = KeyStore.getInstance(KEYSTORE).apply { load(null) }.getKey(name, null) as SecretKey?

    override fun create(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
    }
}
