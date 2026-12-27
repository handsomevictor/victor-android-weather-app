package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.remote.vigilance.FakeArchive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import java.util.Collections

/** Stands for everybody who knows official alerts. */
internal class AlertServers : Dispatcher() {
    val archive = FakeArchive()

    /** What the API of Météo-France answers when it is asked for the map. */
    var api = MockResponse(code = 401)

    /** What the public alert server lists, by the name of the message, wherever the place is. */
    val messages = mutableMapOf<String, String>()
    var isServerDown = false

    /** The countries whose alerts it has. */
    var countries = setOf("us")

    /** What happens while the answer is on its way. */
    var whileAsked: (path: String) -> Unit = {}
    private val requests = Collections.synchronizedList(mutableListOf<String>())

    /** What was asked for since the last time, except from the archive. */
    fun takeRequests(): List<String> = requests.toList().also { requests.clear() }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (listOf("/DPVigilance/", "/alert/", "/sources/").none { path.startsWith(it) }) return archive.answer(request)
        requests += path
        whileAsked(path)
        return when {
            path == "/DPVigilance/v1/cartevigilance/encours" -> api
            path.startsWith("/DPVigilance/") -> MockResponse(code = 404)
            isServerDown -> MockResponse(code = 500)
            path == "/alert/area" -> MockResponse(body = messages.keys.joinToString(prefix = "[", postfix = "]") { "\"$it\"" })
            path == "/sources/area_status" -> MockResponse(body = """{"results": ${countries.map(::source)}}""")
            else -> messages[path.removePrefix("/alert/")]?.let { MockResponse(body = it) } ?: MockResponse(code = 404)
        }
    }

    private fun source(country: String) =
        """{"source_is_official": true, "cap_alert_feed_status": "operating", "authorityCountry": "$country"}"""
}
