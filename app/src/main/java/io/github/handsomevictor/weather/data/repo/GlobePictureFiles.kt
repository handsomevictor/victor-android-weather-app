package io.github.handsomevictor.weather.data.repo

import java.io.File
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The downloaded pictures of the globe. They lie in the cache folder of the app, so Android may delete them at any time.
 *
 * @param limit in bytes. When there is more, the pictures that have not been used for the longest time go first.
 */
class GlobePictureFiles(private val folder: File, private val limit: Long, private val clock: Clock, private val io: CoroutineDispatcher) {
    /** Null when the picture is not on the phone. The time of the file is when it was used last. */
    suspend fun find(name: String): File? = withContext(io) {
        File(folder, name).takeIf { it.isFile }?.also { it.setLastModified(clock.millis()) }
    }

    private val reading = Mutex()
    private val known = MutableStateFlow<Set<String>?>(null)

    /** All that are there, now and after every change. */
    val all: Flow<Set<String>> = flow {
        names()
        emitAll(known.filterNotNull())
    }

    /** All that are there, without counting as a use. */
    suspend fun names(): Set<String> = withContext(io) {
        // One after the other, otherwise an old answer could take the place of a newer one.
        reading.withLock { folder.list().orEmpty().filterNotTo(HashSet()) { it.endsWith(UNFINISHED) }.also { known.value = it } }
    }

    suspend fun save(name: String, picture: ByteArray): File = withContext(io) {
        folder.mkdirs()
        // The name appears when the file is complete, also when the app is stopped in the middle.
        val unfinished = File(folder, "$name$UNFINISHED")
        unfinished.writeBytes(picture)
        val file = File(folder, name)
        if (!unfinished.renameTo(file)) throw IOException("The picture could not be saved")
        file.setLastModified(clock.millis())
        makeRoom(keep = file)
        names()
        file
    }

    suspend fun delete(name: String) = withContext(io) {
        File(folder, name).delete()
        names()
    }

    /** Nobody asks for the others any more. */
    suspend fun keepOnly(names: Set<String>) = withContext(io) {
        folder.listFiles().orEmpty().filter { it.name !in names }.forEach { it.delete() }
        names()
    }

    suspend fun deleteAll() = withContext(io) {
        folder.deleteRecursively()
        names()
    }

    private fun makeRoom(keep: File) {
        val files = folder.listFiles().orEmpty().filter { it != keep }.sortedBy { it.lastModified() }
        var size = files.sumOf { it.length() } + keep.length()
        for (file in files) {
            if (size <= limit) return
            size -= file.length()
            file.delete()
        }
    }

    private companion object {
        const val UNFINISHED = ".part"
    }
}
