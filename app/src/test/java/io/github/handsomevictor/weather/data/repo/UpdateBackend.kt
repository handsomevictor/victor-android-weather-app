package io.github.handsomevictor.weather.data.repo

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.github.GitHubReleases
import io.github.handsomevictor.weather.data.remote.github.ReleaseFiles
import io.github.handsomevictor.weather.domain.update.ApkIdentity
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.guard.end
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.update.ApkReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okio.Buffer
import java.io.File
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

/** An app that gets its updates from a local server, which behaves like GitHub. Only Android itself is not real. */
class UpdateBackend(private val folder: File) : AutoCloseable {
    class TestClock(time: Instant) : Clock() {
        /** Goes on also when the user sets the clock back. */
        var uptime = 0L
            private set
        var time = time
            set(value) {
                uptime += Duration.between(field, value).abs().toMillis()
                field = value
            }

        override fun instant() = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    val clock = TestClock(Instant.parse("2026-12-23T12:05:00Z"))
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val server = MockWebServer()
    val gitHub = FakeGitHub(server)
    val updates = File(folder, "updates")
    val settings = UpdateSettings(PreferenceDataStoreFactory.create(scope = scope) { File(folder, "a.preferences_pb") }, testJson)

    /** What Android finds in the installed app and in the file. */
    val installed = ApkIdentity("weather", "0.1.0", 1, setOf("the developer"))
    var downloaded: ApkIdentity? = ApkIdentity("weather", "0.2.0", 2, setOf("the developer"))
    private val limits = List(2) { MemoryLimiterStore() }

    init {
        server.dispatcher = gitHub
        server.start()
    }

    /** Every call is the app after a restart. */
    fun repository(version: String = "0.1.0"): UpdateRepository {
        val now = { clock.time.toEpochMilli() }
        val uptime = { clock.uptime }
        val (list, files) = limits.map { store ->
            val limiter = RequestLimiter(store, 1_000, 1_000, now = now, uptime = uptime)
            LimitedHttp(
                OkHttpClient(), limiter, now, uptime, firstPause = 1.milliseconds, pauseOn = GitHubReleases.PAUSE_STATUSES,
                hasNetwork = { !gitHub.isOffline },
            )
        }
        val apks = object : ApkReader {
            override fun installed() = this@UpdateBackend.installed
            override fun read(file: File) = downloaded
        }
        return UpdateRepository(
            GitHubReleases(list, server.url("/"), "owner/app", testJson), ReleaseFiles(files), settings, apks,
            AppVersion.of(version)!!, updates, clock, scope, Dispatchers.IO,
        )
    }

    override fun close() {
        end(listOf(scope), meanwhile = {})
        server.close()
    }
}

/** The releases, and files that can be continued. */
class FakeGitHub(private val server: MockWebServer) : Dispatcher() {
    /** The versions with a file, in the order of the list. */
    var versions = listOf("0.2.0")
    var apk = Random(1).nextBytes(300_000)
    var checksum = apk.sha256()
    var onFile: (range: String?) -> MockResponse = ::file

    /** Then every connection breaks. */
    var isOffline = false

    /** These come first, one after the other, whatever is asked. */
    val failures = ArrayDeque<MockResponse>()
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    val names get() = requests.map { it.url.encodedPath.substringAfterLast('/') }

    override fun dispatch(request: RecordedRequest): MockResponse {
        requests += request
        val path = request.url.encodedPath
        val name = path.substringAfterLast('/')
        if (isOffline) return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        return failures.removeFirstOrNull() ?: when {
            path == "/repos/owner/app/releases" -> MockResponse(body = versions.joinToString(",", "[", "]") { release(it) })
            // The files are on another computer than their addresses say.
            path.startsWith("/download/") -> MockResponse(code = 302, headers = headersOf("Location", "/storage/$name"))
            name.endsWith(".sha256") -> MockResponse(body = "$checksum  ${name.removeSuffix(".sha256")}\n")
            name.endsWith(".apk") -> onFile(request.headers["Range"])
            else -> MockResponse(code = 404)
        }
    }

    fun file(range: String?): MockResponse {
        val start = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
        val body = Buffer().write(apk, start, apk.size - start)
        return MockResponse.Builder().code(if (range == null) 200 else 206).body(body).build()
    }

    /** The next answers for the file end in the middle. */
    fun breakFile(times: Int) {
        var left = times
        onFile = { range -> file(range).newBuilder().apply { if (left-- > 0) onResponseBody(SocketEffect.CloseSocket()) }.build() }
    }

    private fun release(version: String): String {
        val files = listOf("weather-v$version.apk" to apk.size, "weather-v$version.apk.sha256" to 90).joinToString { (name, size) ->
            """{"name": "$name", "state": "uploaded", "size": $size, "browser_download_url": "${server.url("/download/$name")}"}"""
        }
        return """{"tag_name": "v$version", "draft": false, "prerelease": true, "body": "Notes of $version", "assets": [$files]}"""
    }
}

fun ByteArray.sha256() = MessageDigest.getInstance("SHA-256").digest(this).toHexString()
