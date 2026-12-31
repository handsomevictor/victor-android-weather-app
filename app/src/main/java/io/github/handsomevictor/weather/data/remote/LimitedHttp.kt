package io.github.handsomevictor.weather.data.remote

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The source answered, but with an error. The body is not kept, it could end up in a log. */
class HttpStatusException(val status: Int) : IOException("HTTP $status")

/** The phone has no network at all. Every other broken connection can also be the fault of the source, or of the way to it. */
class NoNetworkException(cause: IOException? = null) : IOException(cause)

/** The source has said nothing at all, not even a status. */
private class SilentSourceException(cause: SocketTimeoutException) : SocketTimeoutException(cause.message) {
    init { initCause(cause) }
}

/** @property etag for the next request, so that the source can answer "not changed". That comes as a [HttpStatusException] with 304. */
data class TextResponse(val text: String, val fetchedAt: Instant, val etag: String? = null)

/**
 * GET requests to one data source, through its [RequestLimiter].
 *
 * @param firstPause before the first retry. Every further one waits twice as long.
 * @param pauseOn the statuses with which this source asks for a pause.
 * @param hasNetwork what Android says. When a connection breaks, or an earlier answer is there, only Android knows whether there is no
 *   network at all.
 */
class LimitedHttp(
    private val client: OkHttpClient,
    private val limiter: RequestLimiter,
    private val now: () -> Long,
    private val uptime: () -> Long,
    private val firstPause: Duration = 1.seconds,
    private val pauseOn: Set<Int> = setOf(429),
    private val hasNetwork: () -> Boolean = { true },
) {
    /** The same source with the same limits, for example with a client that waits longer. */
    fun with(client: OkHttpClient) = LimitedHttp(client, limiter, now, uptime, firstPause, pauseOn, hasNetwork)

    private class Recent(val uptime: Long, val response: TextResponse)

    private val recent = ConcurrentHashMap<HttpUrl, Recent>()

    /**
     * The same address is not requested again within a minute. The earlier answer is returned instead, with its own time. But not without
     * a network: who asks wants to know what is new, and would take it for an answer of now.
     *
     * @param isKept false for something large that nobody will ask for again.
     * @param retries fewer when somebody else can be asked instead.
     */
    suspend fun get(url: HttpUrl, headers: Headers = headersOf(), isKept: Boolean = true, retries: Int = MAX_RETRIES): TextResponse {
        recentAnswer(url)?.let { return if (hasNetwork()) it else throw NoNetworkException() }
        return retrying(retries) {
            // Another caller may have fetched it while this one was waiting.
            recentAnswer(url) ?: request(url, headers) { TextResponse(it.body.string(), Instant.ofEpochMilli(now()), it.header("ETag")) }
                .also { if (isKept) recent[url] = Recent(uptime(), it) }
        }
    }

    /** For a picture. It is not remembered. */
    suspend fun bytes(url: HttpUrl, retries: Int = MAX_RETRIES): ByteArray = stream(url, retries = retries) { it.body.bytes() }

    /**
     * For an answer that is too large for the memory. It is not remembered.
     *
     * @param headers is asked again before every retry, so that a download can go on where it stopped.
     * @param retries fewer when somebody else can be asked instead.
     * @param read gets the answer while it arrives, on a thread that may wait.
     */
    suspend fun <T> stream(url: HttpUrl, headers: () -> Headers = { headersOf() }, retries: Int = MAX_RETRIES, read: (Response) -> T): T =
        retrying(retries) { request(url, headers(), read) }

    /** Who can ask somebody else does not wait for a silent source a second time. */
    private suspend fun <T> retrying(retries: Int = MAX_RETRIES, request: suspend () -> T): T {
        var retry = 0
        while (true) {
            try {
                return limiter.run(request)
            } catch (e: IOException) {
                // A connection that was closed because nobody waits for it any more looks like a broken one.
                currentCoroutineContext().ensureActive()
                val isHopeless = e is SilentSourceException && retries < MAX_RETRIES
                if (retry >= retries || isHopeless || !e.isWorthARetry()) throw explained(e)
            }
            delay(firstPause * (1 shl retry))
            retry++
        }
    }

    /** Returns after [read] has really ended, also when nobody waits for the answer any more. */
    private suspend fun <T> request(url: HttpUrl, headers: Headers, read: (Response) -> T): T = answer(url, headers) { call, response ->
        if (response.code in pauseOn) throw TooManyRequestsException()
        if (!response.isSuccessful) throw HttpStatusException(response.code)
        coroutineScope {
            // Only a closed connection ends a read that waits for the network.
            val closing = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
            read(response).also { closing.cancel() }
        }
    }

    /** Asks once, also when the same address was requested a moment ago. For testing a key: every status is an answer. */
    suspend fun status(url: HttpUrl, headers: Headers): Int = try {
        limiter.run {
            answer(url, headers) { _, response ->
                if (response.code == 429) throw TooManyRequestsException()
                response.code
            }
        }
    } catch (e: IOException) {
        throw explained(e)
    }

    /**
     * On a thread that may wait, up to the end: closing an answer reads the rest that nobody wanted. For that, Android
     * ends an app that does it on the main thread.
     */
    private suspend fun <T> answer(url: HttpUrl, headers: Headers, use: suspend (Call, Response) -> T): T = withContext(Dispatchers.IO) {
        val call = client.newCall(Request.Builder().url(url).headers(headers).build())
        val response = try { call.await() } catch (e: SocketTimeoutException) { throw SilentSourceException(e) }
        response.use { use(call, it) }
    }

    private fun recentAnswer(url: HttpUrl): TextResponse? {
        recent.values.removeIf { uptime() - it.uptime >= 1.minutes.inWholeMilliseconds }
        return recent[url]?.response
    }

    private fun explained(error: IOException): IOException = when (error) {
        is TooManyRequestsException, is RequestRefusedException, is HttpStatusException -> error
        else -> if (hasNetwork()) error else NoNetworkException(error)
    }

    private fun IOException.isWorthARetry() = when (this) {
        is TooManyRequestsException, is RequestRefusedException, is UnknownHostException -> false
        // Only a part of a large answer was late.
        is SocketTimeoutException -> true
        // The limit for the whole request, see DataModule. The user has already waited long enough.
        is InterruptedIOException -> false
        is HttpStatusException -> status >= 500
        else -> true
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = continuation.resume(response) { _, _, _ -> response.close() }
    })
}
