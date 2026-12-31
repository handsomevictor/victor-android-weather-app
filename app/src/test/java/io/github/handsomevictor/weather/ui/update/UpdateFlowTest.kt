package io.github.handsomevictor.weather.ui.update

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.data.repo.UpdateBackend
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.update.InstallReceiver
import io.github.handsomevictor.weather.update.UpdateInstaller
import io.github.handsomevictor.weather.work.UpdateSchedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The way of the user, from the first tap to the question of Android. The server and the answers of Android are not real. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h1200dp")
class UpdateFlowTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var installer: UpdateInstaller
    private lateinit var backend: UpdateBackend
    private lateinit var model: UpdateViewModel

    @Before
    fun start() {
        backend = UpdateBackend(folder.root)
        // Robolectric keeps this from one test to the next.
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    /** @param asksForPermission true since Android 17 */
    private fun open(asksForPermission: Boolean) {
        installer = UpdateInstaller(app, Dispatchers.IO, asksForPermission)
        val schedule = UpdateSchedule(WorkManager.getInstance(app), backend.settings)
        model = UpdateViewModel(backend.settings, backend.repository(), installer, schedule, backend.scope)
        compose.setContent { AppTheme { UpdateScreen(onBack = {}, model) } }
        waitFor("Not checked yet.")
    }

    @After
    fun stop() = backend.close()

    private fun waitFor(text: String) = try {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("\"$text\" did not come. The page says: ${texts()}", e)
    }

    private fun texts() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
        .flatMap { it.config[SemanticsProperties.Text] }.joinToString(" | ")

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun startedPage(): Intent? = shadowOf(compose.activity).nextStartedActivity
    private fun sessions() = app.packageManager.packageInstaller.mySessions

    /** Android answers only after it has got the whole file. Robolectric then sends one answer by itself, and it does not reach [installer]. */
    private fun waitUntilAndroidHasTheFile() = compose.waitUntil(20_000) {
        shadowOf(app).broadcastIntents.any { it.component?.className == InstallReceiver::class.java.name }
    }

    /** The user leaves the app for that, and comes back. */
    private fun allowInTheSettings() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun answer(status: Int, page: Intent? = null) = installer.onResult(
        Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sessions().last().sessionId).putExtra(PackageInstaller.EXTRA_STATUS, status)
            .putExtra(Intent.EXTRA_INTENT, page),
    )

    @Test
    fun `one tap leads to the question of Android`() {
        open(asksForPermission = true)
        tap("Check now")
        waitFor("There is a new version: 0.2.0.")
        // Nothing is loaded before the user wants it.
        assertEquals(listOf("releases"), backend.gitHub.names)

        tap("Download and install")
        waitFor("Android asks you, and then installs the update.")
        waitUntilAndroidHasTheFile()
        answer(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("question"))
        compose.waitUntil(20_000) { startedPage()?.action == "question" }

        // The user says no. The installer does not come back by itself.
        answer(PackageInstaller.STATUS_FAILURE_ABORTED)
        waitFor("Downloaded and checked.")
        compose.waitForIdle()
        assertEquals(1, sessions().size)
        assertNull(startedPage())
    }

    @Test
    fun `an older Android has to be allowed in the settings first`() {
        open(asksForPermission = false)
        tap("Check now")
        waitFor("There is a new version: 0.2.0.")
        tap("Download and install")
        waitFor("allow this app to install updates")
        assertEquals(0, sessions().size)
        tap("Open the setting")
        val setting = startedPage()!!
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, setting.action)
        assertEquals("package:${app.packageName}", setting.dataString)

        // The user comes back with a yes, and does not have to tap again.
        allowInTheSettings()
        waitFor("Android asks you, and then installs the update.")
        waitUntilAndroidHasTheFile()

        answer(PackageInstaller.STATUS_PENDING_USER_ACTION, Intent("question"))
        compose.waitUntil(20_000) { startedPage()?.action == "question" }
    }

    @Test
    fun `the user can stop at every point`() {
        open(asksForPermission = true)
        tap("Check now")
        waitFor("There is a new version: 0.2.0.")
        tap("Download and install")
        waitFor("Android asks you, and then installs the update.")
        tap("Cancel")
        waitFor("Downloaded and checked.")
        tap("Install")
        waitFor("Android asks you, and then installs the update.")
    }

    @Test
    fun `a problem has a sentence and a way on`() {
        open(asksForPermission = true)
        backend.gitHub.isOffline = true
        tap("Check now")
        waitFor("There is no internet connection.")
        backend.gitHub.isOffline = false
        tap("Check now")
        waitFor("There is a new version: 0.2.0.")
        backend.gitHub.breakFile(times = 4)
        tap("Download and install")
        waitFor("The connection broke.")
        tap("Continue")
        waitFor("Android asks you, and then installs the update.")
    }

    @Test
    fun `the switch is saved`() {
        open(asksForPermission = true)
        tap("Check automatically")
        compose.waitUntil(20_000) { runBlocking { !backend.settings.checksAutomatically.first() } }
        tap("Check automatically")
        compose.waitUntil(20_000) { runBlocking { backend.settings.checksAutomatically.first() } }
    }
}
