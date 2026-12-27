package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.util.Locale

/**
 * The public alert server of KDE. It collects the official alerts of most countries and needs no key. It gives no guarantee, and
 * nobody knows how long it takes from an issuer to the server.
 */
class PublicAlertServer(private val http: LimitedHttp, private val baseUrl: HttpUrl, private val json: Json) {
    /**
     * All messages whose area touches the cell. These are names that the server has given to them, not the ids that their issuers
     * use. The server deletes a message when its source does not list it any more, for example because there is a newer one.
     *
     * @param mayRetry false to ask only once, when the network seems to be bad.
     */
    suspend fun messagesIn(cell: Cell, mayRetry: Boolean = true): Set<String> {
        val url = with(cell.box) {
            baseUrl.newBuilder().addPathSegments("alert/area")
                .addQueryParameter("min_lat", text(south)).addQueryParameter("max_lat", text(north))
                .addQueryParameter("min_lon", text(west)).addQueryParameter("max_lon", text(east))
                .build()
        }
        return json.decodeFromString<Set<String>>(get(url, mayRetry))
    }

    /** Null when it is only a test, or when it has just been deleted. */
    suspend fun message(name: String, cell: Cell, mayRetry: Boolean = true): CapMessage? {
        val url = baseUrl.newBuilder().addPathSegment("alert").addPathSegment(name).build()
        // A message can have 2 MB, and nobody asks for it twice.
        val text = try {
            get(url, mayRetry, isKept = false)
        } catch (e: HttpStatusException) {
            if (e.status == NOT_FOUND) return null else throw e
        }
        return parseCapMessage(text, cell.box)
    }

    /** Those of the countries for which the server has an official source that works. It is asked again with the next check anyway. */
    suspend fun countriesWithAlerts(countryCodes: Set<String>): Set<String> {
        val url = baseUrl.newBuilder().addPathSegments("sources/area_status")
            .apply { countryCodes.sorted().forEach { addQueryParameter("country_codes", it.lowercase()) } }
            .build()
        return json.decodeFromString<StatusAnswer>(get(url, mayRetry = false)).sources
            .filter { it.isOfficial && it.status == "operating" }
            .map { it.countryCode.uppercase() }
            .toSet()
    }

    private suspend fun get(url: HttpUrl, mayRetry: Boolean, isKept: Boolean = true): String =
        (if (mayRetry) http.get(url, isKept = isKept) else http.get(url, isKept = isKept, retries = 0)).text

    /** Two decimals and a dot, whatever the language of the phone is. */
    private fun text(degrees: Double) = "%.2f".format(Locale.ROOT, degrees)

    private companion object {
        const val NOT_FOUND = 404
    }
}

@Serializable
private class StatusAnswer(@SerialName("results") val sources: List<SourceStatus>)

@Serializable
private class SourceStatus(
    @SerialName("authorityCountry") val countryCode: String,
    @SerialName("source_is_official") val isOfficial: Boolean,
    /** Also "redundant to …" when another source has the same alerts. */
    @SerialName("cap_alert_feed_status") val status: String,
)
