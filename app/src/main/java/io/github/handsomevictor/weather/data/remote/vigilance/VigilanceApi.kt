package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.HttpUrl

/** The API of Météo-France. It has the same files as [VigilanceArchive], but always the newest ones, and needs a key. */
class VigilanceApi(private val http: LimitedHttp, private val baseUrl: HttpUrl, private val json: Json) {
    /** @property bulletin null when it is still the one with the [etag] that was asked for. */
    class Answer(val bulletin: Bulletin?, val etag: String?)

    suspend fun bulletin(key: String, etag: String?): Answer {
        val headers = Headers.Builder().add("apikey", key).apply { if (etag != null) add("If-None-Match", etag) }.build()
        return try {
            val response = http.get(url("cartevigilance"), headers)
            Answer(parseBulletin(json, response.text), response.etag)
        } catch (e: HttpStatusException) {
            if (e.status == NOT_MODIFIED && etag != null) Answer(null, etag) else throw e
        }
    }

    /** Null when there are none, which is normal without a serious alert. */
    suspend fun texts(key: String): BulletinTexts? = try {
        parseBulletinTexts(json, http.get(url("textesvigilance"), Headers.headersOf("apikey", key)).text)
    } catch (e: HttpStatusException) {
        if (e.status == NOT_FOUND) null else throw e
    }

    private fun url(product: String) = baseUrl.newBuilder().addPathSegments("DPVigilance/v1/$product/encours").build()

    private companion object {
        const val NOT_MODIFIED = 304
        const val NOT_FOUND = 404
    }
}
