package io.github.handsomevictor.weather.data.repo

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock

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

    /** All that are there, without counting as a use. */
    suspend fun names(): Set<String> = withContext(io) { folder.list().orEmpty().toSet() }

    suspend fun save(name: String, picture: ByteArray): File = withContext(io) {
        folder.mkdirs()
        // The name appears when the file is complete, also when the app is stopped in the middle.
        val unfinished = File(folder, "$name$UNFINISHED")
        unfinished.writeBytes(picture)
        val file = File(folder, name)
        if (!unfinished.renameTo(file)) throw IOException("The picture could not be saved")
        file.setLastModified(clock.millis())
        makeRoom(keep = file)
        file
    }

    suspend fun delete(name: String) = withContext(io) { File(folder, name).delete() }

    /** Nobody asks for the others any more. */
    suspend fun keepOnly(names: Set<String>) = withContext(io) {
        folder.listFiles().orEmpty().filter { it.name !in names }.forEach { it.delete() }
    }

    suspend fun deleteAll() = withContext(io) { folder.deleteRecursively() }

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
