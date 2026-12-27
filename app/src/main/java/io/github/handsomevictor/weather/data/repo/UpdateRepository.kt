package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.UpdateCheck
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.RequestRefusedException
import io.github.handsomevictor.weather.data.remote.TooManyRequestsException
import io.github.handsomevictor.weather.data.remote.github.GitHubReleases
import io.github.handsomevictor.weather.data.remote.github.ReleaseFiles
import io.github.handsomevictor.weather.data.remote.github.StorageException
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.domain.update.newest
import io.github.handsomevictor.weather.domain.update.problemWithUpdate
import io.github.handsomevictor.weather.update.ApkReader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** How far the file of a new version is. */
sealed interface UpdateFile {
    data object None : UpdateFile
    data class Loading(val loaded: Long, val size: Long) : UpdateFile

    /** It is complete. Now it is compared with what the release promises. */
    data object Checking : UpdateFile

    /** It is the promised file, and it was signed by the developer of this app. */
    data class Ready(val file: File) : UpdateFile
    data class Failed(val problem: UpdateProblem) : UpdateFile

    val isBusy: Boolean get() = this is Loading || this is Checking
}

/**
 * New versions of this app: finds them, loads them, and checks that a file is what it should be. A wrong file is deleted at once.
 *
 * @param folder in the cache, where Android can delete it when it needs the space. A file is named after its checksum, so a part of it can
 *   always be continued, also after a restart of the app.
 * @param scope the loading goes on when the page is closed.
 */
class UpdateRepository(
    private val releases: GitHubReleases,
    private val files: ReleaseFiles,
    private val settings: UpdateSettings,
    private val apks: ApkReader,
    private val installed: AppVersion,
    private val folder: File,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val _file = MutableStateFlow<UpdateFile>(UpdateFile.None)
    val file: StateFlow<UpdateFile> = _file.asStateFlow()

    /** Its release is only there when it is newer than this app. */
    val lastCheck: Flow<UpdateCheck?> = settings.lastCheck.map { check ->
        check?.copy(newest = check.newest?.takeIf { it.version > installed })
    }

    private var loading: Job? = null

    /** Returns what went wrong. The result of the last successful check stays then. */
    suspend fun check(): UpdateProblem? = withContext(io) {
        try {
            val answer = releases.all()
            // In the meantime the user may have chosen the version from the last check. The next one finds this version again.
            if (!_file.value.isBusy) save(answer.releases.newest(), answer.time)
            null
        } catch (e: Exception) {
            problem(e)
        }
    }

    private suspend fun save(newest: Release?, time: Instant) {
        // A file that is ready belongs to the version that was found before.
        if (settings.lastCheck.first()?.newest != newest) _file.update { if (it.isBusy) it else UpdateFile.None }
        settings.setLastCheck(UpdateCheck(time, newest))
        if (newest == null || newest.version <= installed) deleteFiles()
    }

    /** The automatic check. Nobody waits for it, so every problem only means: the next time. */
    suspend fun checkIfDue() {
        val last = settings.lastCheck.first()?.time
        if (last == null || !isNewer(last, clock.instant(), CHECK_INTERVAL)) check()
    }

    /** Loads the file of the release and checks it, if that is not done yet. [file] tells how far it is. */
    fun load(release: Release) {
        // Android deletes files in the cache when it needs their space.
        if (_file.value.isBusy || (_file.value as? UpdateFile.Ready)?.file?.exists() == true) return
        // At once, so that a second tap finds it.
        _file.value = UpdateFile.Loading(0, release.apk.size)
        loading = scope.launch { _file.value = loadAndCheck(release) }.apply {
            // When it was cancelled. This comes after the last byte was written.
            invokeOnCompletion { if (it != null) _file.value = UpdateFile.None }
        }
    }

    /** The part that is there stays for the next time. */
    fun cancel() {
        loading?.cancel()
    }

    /** They are of no use any more, for example after the update. */
    fun deleteFiles(except: File? = null) {
        folder.listFiles().orEmpty().forEach { if (it != except) it.delete() }
    }

    private suspend fun loadAndCheck(release: Release): UpdateFile = withContext(io) {
        var file: File? = null
        try {
            val checksum = files.checksum(release.checksumUrl)
            if (checksum == null) {
                UpdateFile.Failed(UpdateProblem.UnreadableAnswer)
            } else {
                folder.mkdirs()
                file = File(folder, "$checksum.apk")
                deleteFiles(except = file)
                files.load(release.apk, file) { _file.value = UpdateFile.Loading(it, release.apk.size) }
                _file.value = UpdateFile.Checking
                val problem = problemWith(file, checksum, release.version)
                if (problem != null) file.delete()
                if (problem == null) UpdateFile.Ready(file) else UpdateFile.Failed(problem)
            }
        } catch (e: Exception) {
            val problem = problem(e)
            val isBroken = problem == UpdateProblem.NoConnection || problem == UpdateProblem.Unreachable
            val hasPart = file != null && file.length() > 0
            UpdateFile.Failed(if (isBroken && hasPart) UpdateProblem.Interrupted else problem)
        }
    }

    private fun problemWith(file: File, checksum: String, version: AppVersion): UpdateProblem? = when {
        file.sha256() != checksum -> UpdateProblem.WrongChecksum
        else -> problemWithUpdate(apks.read(file), apks.installed(), version)
    }

    private fun problem(error: Exception): UpdateProblem = when (error) {
        is RequestRefusedException, is TooManyRequestsException -> UpdateProblem.Paused
        is HttpStatusException -> if (error.status == 404) UpdateProblem.NotFound else UpdateProblem.SourceError
        is NoNetworkException -> UpdateProblem.NoConnection
        is IOException -> UpdateProblem.Unreachable
        is StorageException -> UpdateProblem.NoSpace
        // An answer that is no list of releases, or an address that is none.
        is IllegalArgumentException -> UpdateProblem.UnreadableAnswer
        else -> throw error
    }

    private companion object {
        val CHECK_INTERVAL: Duration = Duration.ofHours(24)
    }
}

/** The file is gone when Android needed its space in the meantime. */
private fun File.sha256(): String = try {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    inputStream().use { input ->
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    digest.digest().toHexString()
} catch (e: IOException) {
    throw StorageException(e)
}
