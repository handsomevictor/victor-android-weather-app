package io.github.handsomevictor.weather.data.remote.github

import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.domain.update.PublishedRelease
import io.github.handsomevictor.weather.domain.update.ReleaseFile
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import java.time.Instant

/** The releases of one repository on GitHub. Reading them needs no account. */
class GitHubReleases(private val http: LimitedHttp, private val api: HttpUrl, private val repository: String, private val json: Json) {
    /** @property time when GitHub said so. That can be a moment ago, see [LimitedHttp.get]. */
    class Answer(val releases: List<PublishedRelease>, val time: Instant)

    /**
     * All of them, page after page. The address for the latest release is of no use here: it leaves out every pre-release.
     *
     * No version of the API is asked for. GitHub ends the support of its versions one day and then refuses requests that name an old one,
     * but an app from years ago must still be able to update itself. See docs/api-notes.md.
     */
    suspend fun all(): Answer {
        val releases = mutableListOf<PublishedRelease>()
        val times = mutableListOf<Instant>()
        for (page in 1..MAX_PAGES) {
            val url = api.newBuilder().addPathSegments("repos/$repository/releases")
                .addQueryParameter("per_page", "$PAGE_SIZE").addQueryParameter("page", "$page").build()
            val response = http.get(url, ACCEPT)
            val found = parseReleases(json, response.text)
            releases += found
            times += response.fetchedAt
            if (found.size < PAGE_SIZE) break
        }
        return Answer(releases, times.min())
    }

    companion object {
        /** Without an account GitHub allows 60 requests per hour. After that it answers with one of these, and wants a pause. */
        val PAUSE_STATUSES = setOf(403, 429)

        /** GitHub does not give more. */
        const val PAGE_SIZE = 100
        private const val MAX_PAGES = 10
        private val ACCEPT = headersOf("Accept", "application/vnd.github+json")
    }
}

internal fun parseReleases(json: Json, text: String): List<PublishedRelease> =
    json.decodeFromString<List<ReleaseJson>>(text).map { release ->
        PublishedRelease(
            tag = release.tag,
            isDraft = release.isDraft,
            notes = release.notes.orEmpty(),
            // A file that is still being uploaded has another state.
            files = release.files.filter { it.state == "uploaded" }.map { ReleaseFile(it.name, it.url, it.size) },
        )
    }

@Serializable
private data class ReleaseJson(
    @SerialName("tag_name") val tag: String,
    @SerialName("draft") val isDraft: Boolean,
    @SerialName("body") val notes: String? = null,
    @SerialName("assets") val files: List<FileJson>,
)

@Serializable
private data class FileJson(val name: String, val state: String, val size: Long, @SerialName("browser_download_url") val url: String)
