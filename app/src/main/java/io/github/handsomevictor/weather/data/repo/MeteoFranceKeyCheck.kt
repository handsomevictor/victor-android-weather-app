package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.RequestRefusedException
import io.github.handsomevictor.weather.data.remote.TooManyRequestsException
import io.github.handsomevictor.weather.data.remote.meteofrance.observationUrl
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.util.Base64

/** What one API of Météo-France says about the key of the user. */
enum class KeyAnswer {
    Accepted,

    /** Wrong or expired. */
    Invalid,

    /** The key does not include this API. */
    NotSubscribed,
    NoConnection,

    /** There is a network, but no answer. */
    Unreachable,
    SourceError,

    /** Not asked, or asked too often. */
    Paused,
}

/** Tries a key with one small real request to each API. */
class MeteoFranceKeyCheck(private val http: LimitedHttp, private val baseUrl: HttpUrl, private val access: MeteoFranceAccess) {
    /** Never throws, except when it is cancelled. */
    suspend fun ask(api: MeteoFranceApi, key: String): KeyAnswer = try {
        when (http.status(url(api), headersOf("apikey", key))) {
            in 200..299 -> KeyAnswer.Accepted
            KeyRefusal.Invalid.status -> KeyAnswer.Invalid
            KeyRefusal.NotSubscribed.status -> KeyAnswer.NotSubscribed
            else -> KeyAnswer.SourceError
        }
    } catch (_: TooManyRequestsException) {
        KeyAnswer.Paused
    } catch (_: RequestRefusedException) {
        KeyAnswer.Paused
    } catch (_: NoNetworkException) {
        KeyAnswer.NoConnection
    } catch (_: IOException) {
        KeyAnswer.Unreachable
    }

    /** The app asks an API again when it has accepted the key, and stops when it has refused it. */
    suspend fun remember(answers: Map<MeteoFranceApi, KeyAnswer>) {
        val before = access.refusals.first()
        access.reset()
        for (api in MeteoFranceApi.entries) {
            val refusal = when (answers[api]) {
                KeyAnswer.Accepted -> null
                KeyAnswer.Invalid -> KeyRefusal.Invalid
                KeyAnswer.NotSubscribed -> KeyRefusal.NotSubscribed
                else -> before[api]
            }
            if (refusal != null) access.refused(api, refusal.status)
        }
    }

    private fun url(api: MeteoFranceApi): HttpUrl = when (api) {
        MeteoFranceApi.Vigilance -> baseUrl.newBuilder().addPathSegments("DPVigilance/v1/cartevigilance/encours").build()
        MeteoFranceApi.Observations -> observationUrl(baseUrl, PARIS_MONTSOURIS)
    }

    private companion object {
        /** It has measured since 1872. */
        const val PARIS_MONTSOURIS = "75114001"
    }
}

/**
 * The key as it has to be sent. What people copy often has line breaks, quotes, or the name of the header in front.
 *
 * @return null when nothing is left, or when it contains something that no key contains.
 */
fun cleanKey(pasted: String): String? = pasted
    .filterNot { it.isWhitespace() || it in "\"'\u200B\uFEFF" }
    .replaceFirst(Regex("^apikey:", RegexOption.IGNORE_CASE), "")
    .takeIf { key -> key.isNotEmpty() && key.all { it in '!'..'~' } }

/** When the key ends by itself, null when it does not say so. Its second part is JSON in Base64. */
fun keyExpiry(key: String): Instant? = try {
    val content = String(Base64.getUrlDecoder().decode(key.split('.').getOrElse(1) { "" }))
    Json.parseToJsonElement(content).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.let(Instant::ofEpochSecond)
} catch (_: IllegalArgumentException) {
    null
} catch (_: DateTimeException) {
    null
}
