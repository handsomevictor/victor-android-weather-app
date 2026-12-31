package io.github.handsomevictor.weather.data.remote.globe

import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.Instant

/** @property json the list of its pictures, in the format of tools/globe/build.py. */
class FoundForecast(val forecast: GlobeForecast, val json: String)

/**
 * Somebody who has the pictures of the globe. The name of a picture says what is on it. So the same name is the same picture everywhere, and
 * when one source has a problem, the next one can be asked for it.
 */
interface GlobeSource {
    /** Whether "nothing newer" is true for everybody. Another source could only have less. */
    val knowsNewest: Boolean get() = false

    /**
     * Null when there is nothing newer than [known].
     *
     * @param known the start of the forecast that is on the phone.
     */
    suspend fun newest(known: Instant?, now: Instant): FoundForecast?

    /** A PNG file. An HttpStatusException with 404 means that this source does not have it, or not any more. */
    suspend fun picture(frame: GlobeFrame): ByteArray

    /**
     * The same picture with more detail, for a globe that is zoomed in. The best one first, and what to take when it is not there yet. [picture]
     * gets them, too. Empty when this source has none.
     */
    fun detailed(frame: GlobeFrame): List<GlobeFrame> = emptyList()
}

/**
 * The pictures that GitHub makes for us from the same data. They come some hours later, because GitHub does not start its work in time.
 *
 * @param address ends with a slash. A debug build can change it, so it is asked for every time.
 */
class PublishedGlobe(
    private val http: LimitedHttp, private val address: suspend () -> HttpUrl, private val json: Json, private val computation: CoroutineDispatcher,
) : GlobeSource {
    override suspend fun newest(known: Instant?, now: Instant): FoundForecast? {
        val text = http.get(address().newBuilder().addPathSegment(MANIFEST).build(), retries = RETRIES).text
        val forecast = withContext(computation) { parseGlobeManifest(json, text) }
        return FoundForecast(forecast, text).takeIf { known == null || forecast.run > known }
    }

    override suspend fun picture(frame: GlobeFrame): ByteArray = http.bytes(address().newBuilder().addPathSegment(frame.file).build(), RETRIES)

    private companion object {
        const val MANIFEST = "manifest.json"

        /** Somebody looks at an empty globe and waits for a word. They can try again themselves. */
        const val RETRIES = 1
    }
}
