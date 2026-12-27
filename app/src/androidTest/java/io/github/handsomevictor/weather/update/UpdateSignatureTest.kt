package io.github.handsomevictor.weather.update

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.apksig.ApkSigner
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.LimiterState
import io.github.handsomevictor.weather.data.remote.LimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.github.GitHubReleases
import io.github.handsomevictor.weather.data.remote.github.ReleaseFiles
import io.github.handsomevictor.weather.data.repo.UpdateFile
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.ReleaseFile
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.source
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.time.Clock
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.minutes

/**
 * What the app does with a file that it has loaded, when the file is a real APK with a real signature. Only a real Android can check one. In
 * UpdateRepositoryTest the certificates are made up.
 *
 * The checksum always fits: whoever can put another file into a release can change its checksum, too. So only the signature is left.
 *
 * The two keys are made for each test inside of the key store of this device, which never gives them out, and they are deleted after it.
 */
@RunWith(AndroidJUnit4::class)
class UpdateSignatureTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "signature-test")
    private val updates = File(folder, "updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val version = AppVersion.of(BuildConfig.VERSION_NAME)!!

    @Before
    fun prepare() {
        folder.mkdirs()
        for (name in listOf(OURS, FOREIGN)) {
            val use = KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512).setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply { initialize(use.build()) }.generateKeyPair()
        }
    }

    @After
    fun cleanUp() {
        scope.cancel()
        folder.deleteRecursively()
        keys.deleteEntry(OURS)
        keys.deleteEntry(FOREIGN)
    }

    /** This app without its code and its pictures. For Android it is a complete app, and it is small. */
    private fun unsigned(content: String): File {
        val file = File(folder, "$content.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
            }
            ZipFile(context.applicationInfo.sourceDir).use { own ->
                for (name in listOf("AndroidManifest.xml", "resources.arsc")) put(name, own.getInputStream(own.getEntry(name)).use { it.readBytes() })
            }
            put("assets/text.txt", "The $content file".toByteArray())
        }
        return file
    }

    private fun signed(content: String, key: String): File {
        val entry = keys.getEntry(key, null) as KeyStore.PrivateKeyEntry
        val signer = ApkSigner.SignerConfig.Builder("test", entry.privateKey, listOf(entry.certificate as X509Certificate)).build()
        val file = File(folder, "$content.apk")
        ApkSigner.Builder(listOf(signer)).setInputApk(unsigned(content)).setOutputApk(file).build().sign()
        return file
    }

    /** Loads [file] from a server while the app that is installed is signed with our key. Only the installed app and the server are not real. */
    private fun load(file: File): UpdateFile {
        val installed = signed("installed", OURS)
        val real = SystemApkReader(context)
        val apks = object : ApkReader by real {
            override fun installed() = checkNotNull(real.read(installed))
        }
        val server = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath == "/checksum") file.checksum().toResponseBody() else file.source().buffer().asResponseBody()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }.build()
        val now = System::currentTimeMillis
        val limits = object : LimiterStore {
            override suspend fun load() = LimiterState()
            override suspend fun save(state: LimiterState) = Unit
        }
        val http = LimitedHttp(server, RequestLimiter(limits, 1_000, 1_000, now = now, uptime = now), now, now)
        val settings = UpdateSettings(PreferenceDataStoreFactory.create(scope = scope) { File(folder, "settings.preferences_pb") }, Json)
        val address = "https://localhost/".toHttpUrl()
        val repository = UpdateRepository(
            GitHubReleases(http, address, "owner/app", Json), ReleaseFiles(http), settings, apks, version, updates, Clock.systemUTC(), scope, Dispatchers.IO,
        )
        repository.load(Release(version, "", ReleaseFile("weather.apk", "${address}apk", file.length()), "${address}checksum"))
        return runBlocking { withTimeout(1.minutes) { repository.file.first { it !is UpdateFile.Loading && it !is UpdateFile.Checking } } }
    }

    private fun File.checksum() = MessageDigest.getInstance("SHA-256").digest(readBytes()).toHexString() + "  weather.apk"

    private fun assertRefused(problem: UpdateProblem, file: File) {
        assertEquals(UpdateFile.Failed(problem), load(file))
        assertEquals("A refused file stays", emptyList<File>(), updates.listFiles().orEmpty().toList())
    }

    @Test
    fun aFileWithTheSameKeyIsAccepted() {
        val file = signed("new", OURS)
        val result = load(file)
        assertEquals(UpdateFile.Ready::class, result::class)
        assertArrayEquals(file.readBytes(), (result as UpdateFile.Ready).file.readBytes())
    }

    @Test
    fun aFileWithAnotherKeyIsRefused() = assertRefused(UpdateProblem.WrongSignature, signed("new", FOREIGN))

    /** Android does not read a file as an app when its signature does not fit. */
    @Test
    fun aFileThatWasChangedAfterwardsIsRefused() {
        val file = signed("new", OURS)
        assertNotNull(SystemApkReader(context).read(file))
        val bytes = file.readBytes()
        bytes[bytes.toString(Charsets.ISO_8859_1).indexOf("The new file")] = 't'.code.toByte()
        file.writeBytes(bytes)
        assertEquals("the new file", ZipFile(file).use { it.getInputStream(it.getEntry("assets/text.txt")).reader().readText() })
        assertRefused(UpdateProblem.WrongApp, file)
    }

    @Test
    fun aFileWithoutASignatureIsRefused() = assertRefused(UpdateProblem.WrongApp, unsigned("new"))

    private companion object {
        const val OURS = "signature-test-ours"
        const val FOREIGN = "signature-test-foreign"
    }
}
