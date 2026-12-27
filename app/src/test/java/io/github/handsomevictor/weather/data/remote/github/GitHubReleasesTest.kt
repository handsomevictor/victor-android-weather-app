package io.github.handsomevictor.weather.data.remote.github

import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.domain.update.PublishedRelease
import io.github.handsomevictor.weather.domain.update.ReleaseFile
import io.github.handsomevictor.weather.domain.update.newest
import io.github.handsomevictor.weather.domain.update.releaseNotes
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.nextRequest
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class GitHubReleasesTest {
    @Test
    fun `real answers are read`() {
        val releases = parseReleases(testJson, fixture("github/releases_real.json"))
        assertEquals(listOf("2026.12.23-1-android", "2026.12.02-5-android", "v65.1", "v64.0-beta2"), releases.map { it.tag })
        assertEquals(listOf(2, 2, 1, 1), releases.map { it.files.size })
        assertEquals(
            ReleaseFile(
                "StreetComplete-v65.1.apk",
                "https://github.com/streetcomplete/StreetComplete/releases/download/v65.1/StreetComplete-v65.1.apk", 82_322_021,
            ),
            releases[2].files.single(),
        )
        assertEquals("Follow hiking and cycling routes from the map", releaseNotes(releases[0].notes, "English").first().text)
        // They are releases of other apps.
        assertNull(releases.newest())
    }

    @Test
    fun `only what the app needs has to be there`() {
        fun file(name: String, state: String) = """{"name": "$name", "state": "$state", "size": 7, "browser_download_url": "https://example.org/$name"}"""
        val text = """[{"tag_name": "v0.2.0", "draft": true, "prerelease": true, "body": null, "immutable": false,
            "assets": [${file("a.apk", "uploaded")}, ${file("b.apk", "starter")}]}]"""
        val expected = PublishedRelease("v0.2.0", isDraft = true, notes = "", files = listOf(ReleaseFile("a.apk", "https://example.org/a.apk", 7)))
        assertEquals(listOf(expected), parseReleases(testJson, text))
        assertEquals(emptyList<PublishedRelease>(), parseReleases(testJson, "[]"))
    }

    @Test
    fun `another answer is no list of releases`() {
        for (text in listOf("", "<html>", """{"message": "Not Found"}""", """[{"tag_name": "v0.2.0"}]""")) {
            assertThrows<SerializationException>(text) { parseReleases(testJson, text) }
        }
    }

    @Test
    fun `all pages are read, without an account and without a version of the API`() = MockWebServer().use { server ->
        server.start()
        fun page(tags: List<String>) = tags.joinToString(",", "[", "]") { """{"tag_name": "$it", "draft": false, "assets": []}""" }
        server.enqueue(MockResponse(body = page(List(GitHubReleases.PAGE_SIZE) { "v0.1.$it" })))
        server.enqueue(MockResponse(body = page(listOf("v0.9.0"))))
        val limiter = RequestLimiter(MemoryLimiterStore(), 30, 100, now = { 0 }, uptime = { 0 })
        val releases = GitHubReleases(LimitedHttp(OkHttpClient(), limiter, { 0 }, { 0 }), server.url("/"), "owner/app", testJson)

        val tags = runBlocking { releases.all() }.releases.map { it.tag }
        assertEquals(GitHubReleases.PAGE_SIZE + 1, tags.size)
        assertEquals("v0.9.0", tags.last())
        val requests = List(2) { server.nextRequest() }
        assertEquals(listOf("1", "2"), requests.map { it.url.queryParameter("page") })
        for (request in requests) {
            assertEquals("/repos/owner/app/releases", request.url.encodedPath)
            assertEquals("100", request.url.queryParameter("per_page"))
            assertEquals("application/vnd.github+json", request.headers["Accept"])
            assertNull(request.headers["X-GitHub-Api-Version"])
            assertNull(request.headers["Authorization"])
        }
        assertEquals(2, server.requestCount)
    }
}
