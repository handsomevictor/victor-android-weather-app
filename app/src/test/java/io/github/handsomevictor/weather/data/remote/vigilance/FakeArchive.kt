package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.fixture
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.util.Collections

/** The archive of the French bulletins: its files, and both lists of its folders as the servers write them. */
internal class FakeArchive {
    /** By the path below the archive, as in "2026/10/20/140145/CDP_CARTE_EXTERNE.json". */
    val files = mutableMapOf<String, String>()

    /** It has moved, for example. */
    var isStoreBroken = false
    var isPageBroken = false

    /** Nothing works, for example during maintenance. */
    var isDown = false
    private val requests = Collections.synchronizedList(mutableListOf<String>())

    /** What was asked for since the last time. */
    fun takeRequests(): List<String> = requests.toList().also { requests.clear() }

    /** @param map the name of a real bulletin in the fixtures, as in "2026-10-20_1401". */
    fun publish(folder: String, map: String? = null, texts: String? = null) {
        if (map != null) files["$folder/CDP_CARTE_EXTERNE.json"] = fixture("vigilance/map_$map.json")
        if (texts != null) files["$folder/CDP_TEXTES_VIGILANCE.json"] = fixture("vigilance/texts_$texts.json")
    }

    fun answer(request: RecordedRequest): MockResponse {
        val isStore = request.url.encodedPath.startsWith("/store/")
        val path = (request.url.queryParameter("prefix") ?: request.url.encodedPath).substringAfter("data/vigilance/metropole/")
        requests += if (isStore) path else "page: $path"
        return when {
            isDown -> MockResponse(code = 503)
            isStore && isStoreBroken -> MockResponse(code = 404)
            !isStore && isPageBroken -> MockResponse(code = 503)
            path.endsWith("/") -> MockResponse(body = if (isStore) storeList(path) else pageList(path))
            else -> files[path]?.let { MockResponse(body = it) } ?: MockResponse(code = 404)
        }
    }

    private fun foldersOf(day: String) =
        files.keys.filter { it.startsWith(day) }.map { it.removePrefix(day).substringBefore('/') }.distinct()

    private fun storeList(day: String): String {
        val prefix = "<Prefix>data/vigilance/metropole/$day"
        return foldersOf(day).joinToString("", "<ListBucketResult><Name>meteofrance</Name>$prefix</Prefix>", "</ListBucketResult>") {
            "<CommonPrefixes>$prefix$it/</Prefix></CommonPrefixes>"
        }
    }

    private fun pageList(day: String): String {
        val folders = foldersOf(day)
        if (folders.isEmpty()) return "<html><body><h1>No Files Available for Listing</h1></body></html>"
        return folders.joinToString("", """<table id="list"><tr><td><a href="../">..</a></td></tr>""", "</table>") {
            "<tr>\n<td><a href=\"/meteofrance/data/vigilance/metropole/$day$it/\">$it/</a></td>\n<td></td>\n</tr>"
        }
    }
}
