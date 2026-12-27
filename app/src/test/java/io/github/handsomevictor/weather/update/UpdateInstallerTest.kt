package io.github.handsomevictor.weather.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** What the page learns from the answers of Android. The real installer is in UpdateInstallTest, on an emulator. */
@RunWith(RobolectricTestRunner::class)
class UpdateInstallerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val installer = UpdateInstaller(context, Dispatchers.Unconfined)
    private val question = Intent("question")
    private lateinit var file: File

    @Before
    fun makeFile() {
        file = folder.newFile().apply { writeBytes(ByteArray(1_000)) }
    }

    /** Hands the file over and returns the number of the session. */
    private fun install(): Int = runBlocking {
        installer.install(file)
        context.packageManager.packageInstaller.mySessions.last().sessionId
    }

    private fun result(session: Int, status: Int, page: Intent? = null, developer: Int? = null) = Intent()
        .putExtra(PackageInstaller.EXTRA_SESSION_ID, session).putExtra(PackageInstaller.EXTRA_STATUS, status).putExtra(Intent.EXTRA_INTENT, page)
        .apply { if (developer != null) putExtra(PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON, developer) }

    @Test
    fun `Android asks, and the user says no`() {
        val session = install()
        assertEquals(InstallState.Working, installer.state.value)
        installer.onResult(result(session, PackageInstaller.STATUS_PENDING_USER_ACTION, question))
        assertEquals("question", (installer.state.value as InstallState.Asking).question.action)
        installer.onAsked()
        assertEquals(InstallState.Working, installer.state.value)
        installer.onResult(result(session, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals(InstallState.Idle, installer.state.value)
    }

    @Test
    fun `every failure has its own reason`() {
        val problems = mapOf(
            PackageInstaller.STATUS_FAILURE to InstallProblem.Unknown,
            PackageInstaller.STATUS_FAILURE_BLOCKED to InstallProblem.Blocked,
            PackageInstaller.STATUS_FAILURE_CONFLICT to InstallProblem.Unknown,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE to InstallProblem.Incompatible,
            PackageInstaller.STATUS_FAILURE_INVALID to InstallProblem.Unknown,
            PackageInstaller.STATUS_FAILURE_STORAGE to InstallProblem.NoSpace,
            PackageInstaller.STATUS_FAILURE_TIMEOUT to InstallProblem.Unknown,
        )
        for ((status, problem) in problems) {
            installer.onResult(result(install(), status))
            assertEquals(InstallState.Failed(problem), installer.state.value)
        }
    }

    @Test
    fun `a check of the developer that failed is no answer of the user`() {
        val problems = mapOf(
            PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_UNKNOWN to InstallProblem.DeveloperNotChecked,
            PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_NETWORK_UNAVAILABLE to InstallProblem.DeveloperNotChecked,
            PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_DEVELOPER_BLOCKED to InstallProblem.DeveloperRefused,
        )
        for ((reason, problem) in problems) {
            installer.onResult(result(install(), PackageInstaller.STATUS_FAILURE_ABORTED, page = question, developer = reason))
            val state = installer.state.value as InstallState.Failed
            assertEquals(problem, state.problem)
            assertEquals("question", state.explanation?.action)
        }
    }

    @Test
    fun `the results of earlier attempts do not count`() {
        val first = install()
        installer.onResult(result(first, PackageInstaller.STATUS_FAILURE_STORAGE))
        val second = install()
        assertTrue(first != second)
        installer.onResult(result(first, PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertEquals(InstallState.Working, installer.state.value)
        runBlocking { installer.cancel() }
        installer.onResult(result(second, PackageInstaller.STATUS_PENDING_USER_ACTION, question))
        assertEquals(InstallState.Idle, installer.state.value)
    }

    @Test
    fun `an answer that comes after a restart of the app still counts`() {
        val restarted = UpdateInstaller(context, Dispatchers.Unconfined)
        restarted.onResult(result(install(), PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
        assertEquals(InstallState.Failed(InstallProblem.Incompatible), restarted.state.value)
    }

    @Test
    fun `a file that is gone is no crash`() = runBlocking {
        installer.install(File(folder.root, "nothing"))
        assertTrue(installer.state.value is InstallState.Failed)
    }
}
