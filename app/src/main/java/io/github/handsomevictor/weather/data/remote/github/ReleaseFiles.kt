package io.github.handsomevictor.weather.data.remote.github

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.domain.update.ReleaseFile
import io.github.handsomevictor.weather.domain.update.checksumIn
import okhttp3.Headers
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** The phone cannot keep the file. */
class StorageException(cause: Throwable? = null) : RuntimeException(cause)

/** Loads the files of a release. They come from another server than the list of releases. */
class ReleaseFiles(private val http: LimitedHttp) {
    /** Null when the answer is no checksum. */
    suspend fun checksum(url: String): String? = checksumIn(http.get(url.toHttpUrl()).text)

    /**
     * Loads [source] into [target]. What is there already is not loaded again: the caller has to make sure that it belongs to the same
     * file.
     *
     * @param onProgress gets the number of bytes that are there.
     */
    suspend fun load(source: ReleaseFile, target: File, onProgress: (Long) -> Unit) {
        if (target.length() > source.size) target.delete()
        onProgress(target.length())
        if (target.length() == source.size) return
        // Android makes a second copy of it when it installs.
        if (target.absoluteFile.parentFile!!.usableSpace < 2 * source.size - target.length()) throw StorageException()
        try {
            http.stream(source.url.toHttpUrl(), headers = { rest(target) }) { receive(it, source.size, target, onProgress) }
        } catch (e: HttpStatusException) {
            // There is nothing after this part, so it is not the beginning of this file. The next attempt starts again.
            if (e.status == 416) target.delete()
            throw e
        }
    }

    private fun rest(target: File): Headers =
        if (target.length() == 0L) headersOf("Accept-Encoding", "identity") else headersOf("Range", "bytes=${target.length()}-")

    private fun receive(response: Response, size: Long, target: File, onProgress: (Long) -> Unit) {
        // Without this status the server starts from the beginning, whatever was asked for.
        val continues = response.code == 206
        var loaded = if (continues) target.length() else 0
        val source = response.body.source()
        val buffer = ByteArray(64 * 1024)
        storing { FileOutputStream(target, continues) }.use { output ->
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                storing { output.write(buffer, 0, count) }
                loaded += count
                // Never more than what was promised. The checksum will not fit.
                if (loaded > size) return
                onProgress(loaded)
            }
        }
        if (loaded < size) throw IOException("The answer ended too early")
    }

    /** Tells an error of the storage from an error of the connection. */
    private inline fun <T> storing(write: () -> T): T = try {
        write()
    } catch (e: IOException) {
        throw StorageException(e)
    }
}
