package io.github.handsomevictor.weather.update

import android.accessibilityservice.AccessibilityService
import android.os.ParcelFileDescriptor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.apksig.ApkSigner
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.core.AppLanguage
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.domain.update.problemWithUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate

/** What only a real Android can show: how it reads the signature of a file, and that it asks the user before it installs one. */
@RunWith(AndroidJUnit4::class)
class UpdateInstallTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "update-test")
    private val apks = SystemApkReader(context)

    /** The file that this app was installed from. It is a right update to the same version. */
    private val ownFile = File(context.applicationInfo.sourceDir)

    @Before
    fun prepare() {
        folder.mkdirs()
        AppLanguage.English.apply(compose.activity)
    }

    @After
    fun cleanUp() {
        folder.deleteRecursively()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY)
        AppLanguage.System.apply(compose.activity)
    }

    private fun problemWith(file: File) = problemWithUpdate(apks.read(file), apks.installed(), AppVersion.of(BuildConfig.VERSION_NAME)!!)

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.reader().readText() }

    @Test
    fun aFileFromTheSameDeveloperIsAccepted() {
        val installed = apks.installed()
        assertEquals(1, installed.certificates.size)
        assertEquals(installed, apks.read(ownFile))
        assertNull(problemWith(ownFile))
    }

    @Test
    fun aFileWithAnotherSignatureIsRefused() {
        val file = File(folder, "signed-again.apk")
        signAgain(ownFile, file)
        assertEquals(apks.installed().packageName, apks.read(file)?.packageName)
        assertEquals(UpdateProblem.WrongSignature, problemWith(file))
    }

    /** With a key that this device makes for this test. */
    private fun signAgain(file: File, target: File) {
        val use = KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512).setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply { initialize(use.build()) }.generateKeyPair()
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getEntry(KEY, null) as KeyStore.PrivateKeyEntry
        val signer = ApkSigner.SignerConfig.Builder("test", key.privateKey, listOf(key.certificate as X509Certificate)).build()
        ApkSigner.Builder(listOf(signer)).setInputApk(file).setOutputApk(target).setV1SigningEnabled(false).build().sign()
    }

    @Test
    fun anotherAppIsRefused() {
        // The app with these tests. It has the same signature.
        val file = File(instrumentation.context.applicationInfo.sourceDir)
        assertEquals(apks.installed().certificates, apks.read(file)?.certificates)
        assertEquals(UpdateProblem.WrongApp, problemWith(file))
    }

    @Test
    fun aDamagedFileIsRefused() {
        val changed = ownFile.copyTo(File(folder, "changed.apk"))
        RandomAccessFile(changed, "rw").use { file ->
            file.seek(file.length() / 2)
            val byte = file.read()
            file.seek(file.length() / 2)
            file.write(byte xor 1)
        }
        assertTrue("${problemWith(changed)}", problemWith(changed) in setOf(UpdateProblem.WrongApp, UpdateProblem.WrongSignature))
        val short = File(folder, "short.apk").apply { writeBytes(ownFile.inputStream().use { it.readNBytes(100_000) }) }
        assertEquals(UpdateProblem.WrongApp, problemWith(short))
        assertEquals(UpdateProblem.WrongApp, problemWith(File(folder, "text.apk").apply { writeText("<html>") }))
    }

    @Test
    fun androidAsksBeforeItInstalls() {
        // This stays: Android ends the app, and so the test, when the permission is taken away again.
        shell("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
        waitFor("the app") { compose.onAllNodes(isSelectable() and hasText("Settings")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isSelectable() and hasText("Settings")).performClick()
        compose.onNodeWithText("Check for updates").performScrollTo().performClick()
        waitFor("the update page") { compose.onAllNodes(hasText("Check now")).fetchSemanticsNodes().isNotEmpty() }

        // The answers of Android go to the installer of the app, and its page opens the question.
        runBlocking { UpdateInstaller(context, Dispatchers.IO).install(ownFile) }
        waitFor("the question") { frontApp().endsWith("packageinstaller") }
        assertEquals(1, context.packageManager.packageInstaller.mySessions.size)

        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        waitFor("the page after a no") { frontApp() == context.packageName }
        waitFor("the end of the session") { context.packageManager.packageInstaller.mySessions.isEmpty() }
        compose.onNodeWithText("Check now").assertExists()
    }

    private fun frontApp(): String = instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString().orEmpty()

    private fun waitFor(what: String, condition: () -> Boolean) {
        // Android reads the whole file before it asks. That takes long on a busy computer.
        val end = System.nanoTime() + 120_000_000_000
        while (!condition()) {
            // The page stands still in a test until somebody asks it to go on.
            compose.waitForIdle()
            check(System.nanoTime() < end) { "Waited too long for $what. In front: ${frontApp()}" }
            Thread.sleep(100)
        }
    }

    private companion object {
        const val KEY = "update-test"
    }
}
