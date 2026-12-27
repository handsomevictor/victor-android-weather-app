package io.github.handsomevictor.weather.update

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionInfo
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Why Android did not install the file. */
enum class InstallProblem {
    /** The phone, or whoever manages it, does not allow it. */
    Blocked,

    /** The new version does not run on this phone. */
    Incompatible,
    NoSpace,

    /** Android wants to know who the developer is, and could not find out. */
    DeveloperNotChecked,

    /** Android refuses the developer of the app. */
    DeveloperRefused,
    Unknown,
}

/** How far the installation is. */
sealed interface InstallState {
    data object Idle : InstallState

    /** Android has the file, or gets it. When the user agrees, it closes the app and installs the new version. */
    data object Working : InstallState

    /** Android wants to ask the user. Only a visible page can open the [question]. */
    data class Asking(val question: Intent) : InstallState

    /** @param explanation a page of Android that says more about it, if there is one. */
    data class Failed(val problem: InstallProblem, val explanation: Intent? = null) : InstallState
}

/**
 * Hands a file to the installer of Android, which asks the user before it installs anything. The app demands this question. It also does
 * not have the permission for updates without one.
 *
 * @param asksForPermission whether Android itself asks if this app may install anything, right before the question about the file. It does
 * since version 17, and there the user can also allow it for one time only. In older versions it is a switch in the settings of the phone.
 */
class UpdateInstaller(
    private val context: Context,
    private val io: CoroutineDispatcher,
    private val asksForPermission: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN,
) {
    private val installer = context.packageManager.packageInstaller
    private val _state = MutableStateFlow<InstallState>(InstallState.Idle)
    val state: StateFlow<InstallState> = _state.asStateFlow()

    /** The current attempt. Null after a start of the app: then the answer to an earlier attempt can still come. */
    @Volatile
    private var session: Int? = null

    /** Whether Android takes a file from this app now. */
    fun isAllowed(): Boolean = asksForPermission || context.packageManager.canRequestPackageInstalls()

    suspend fun install(file: File) {
        if (_state.value == InstallState.Working) return
        _state.value = InstallState.Working
        try {
            withContext(io) {
                giveUp()
                handOver(file)
            }
        } catch (e: IOException) {
            fail(InstallProblem.NoSpace, e)
        } catch (e: SecurityException) {
            fail(InstallProblem.Blocked, e)
        } catch (e: RuntimeException) {
            fail(InstallProblem.Unknown, e)
        }
    }

    /** When the user has changed their mind before they answered. */
    suspend fun cancel() {
        withContext(io) { giveUp() }
        _state.value = InstallState.Idle
    }

    /** The question is on the screen now. */
    fun onAsked() {
        _state.value = InstallState.Working
    }

    /** Ends earlier attempts, for example a question that was never answered. Their results do not count any more. */
    private fun giveUp() {
        session = SessionInfo.INVALID_ID
        for (old in installer.mySessions) {
            try {
                installer.abandonSession(old.sessionId)
            } catch (e: SecurityException) {
                Log.i(TAG, "Session ${old.sessionId} has ended by itself", e)
            }
        }
    }

    private fun handOver(file: File) {
        val parameters = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            setRequireUserAction(SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(parameters)
        installer.openSession(id).use { open ->
            open.openWrite("weather.apk", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
                open.fsync(output)
            }
            session = id
            // Mutable, because Android adds the result to it.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            open.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags).intentSender)
        }
    }

    /** What [InstallReceiver] got from Android. */
    fun onResult(result: Intent) {
        val from = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, SessionInfo.INVALID_ID)
        if (session != null && session != from) return
        val status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val page = IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> _state.value = InstallState.Idle
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                _state.value = if (page == null) InstallState.Failed(InstallProblem.Unknown) else InstallState.Asking(page)
            else -> {
                Log.w(TAG, "Status $status: ${result.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                val problem = problem(status, result.getIntExtra(DEVELOPER_CHECK, NO_REASON))
                _state.value = if (problem == null) InstallState.Idle else InstallState.Failed(problem, page)
            }
        }
    }

    /** Null when the user has said no. */
    private fun problem(status: Int, developerCheck: Int): InstallProblem? = when {
        developerCheck == PackageInstaller.DEVELOPER_VERIFICATION_FAILED_REASON_DEVELOPER_BLOCKED -> InstallProblem.DeveloperRefused
        developerCheck != NO_REASON -> InstallProblem.DeveloperNotChecked
        status == PackageInstaller.STATUS_FAILURE_ABORTED -> null
        status == PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallProblem.Blocked
        status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallProblem.Incompatible
        status == PackageInstaller.STATUS_FAILURE_STORAGE -> InstallProblem.NoSpace
        else -> InstallProblem.Unknown
    }

    private fun fail(problem: InstallProblem, error: Exception) {
        Log.w(TAG, "Not installed", error)
        _state.value = InstallState.Failed(problem)
    }

    private companion object {
        const val TAG = "Update"

        /** Older versions of Android never send it. */
        @SuppressLint("InlinedApi")
        const val DEVELOPER_CHECK = PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON
        const val NO_REASON = -1
    }
}
