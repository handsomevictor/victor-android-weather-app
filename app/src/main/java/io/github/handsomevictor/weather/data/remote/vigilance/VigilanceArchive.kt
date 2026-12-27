package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * All bulletins of Météo-France, as public files on data.gouv.fr. They need no key.
 *
 * Every publication makes a new folder, with its time as the name. Some bring only new texts and no map. The list of the folders
 * of a day is tiny and a file never changes, so a check without news costs one small request.
 *
 * @param storeUrl where data.gouv.fr keeps the files. A new folder is in its list within seconds.
 * @param pageUrl the public page with the same list. There a new folder appears up to ten minutes later, and then not in every
 * answer. So it is only asked when the store does not answer.
 * @param hurry how long both ways together may take when the caller is in a hurry.
 * @param longestForTexts how long both ways together may take for the texts. The alert waits for them, and is as good without them.
 */
class VigilanceArchive(
    private val http: LimitedHttp,
    storeUrl: HttpUrl,
    pageUrl: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    private val hurry: Duration = Duration.ofSeconds(5),
    private val longestForTexts: Duration = Duration.ofSeconds(30),
) {
    /** Where the last checks have looked, so that nothing is asked twice. A folder is written as "2026/12/22/150017". */
    @Serializable
    data class Memory(
        /** Of the newest map. */
        val map: String? = null,
        /** Newer folders that have no map. */
        val withoutMap: Set<String> = emptySet(),
        /** Texts are only in newer folders than this one. */
        val texts: String? = null,
    )

    /** @property news null when there is nothing new, which is the normal case. */
    class Answer<T>(val news: T?, val memory: Memory)

    private val store = Way(files = storeUrl.newBuilder().addPathSegments("data/$PRODUCT").build()) { day ->
        storeUrl.newBuilder()
            .addQueryParameter("list-type", "2")
            .addQueryParameter("delimiter", "/")
            .addQueryParameter("prefix", "data/$PRODUCT/$day/")
            .build()
    }

    private val page = Way(files = pageUrl.newBuilder().addPathSegments("meteofrance/data/$PRODUCT").build()) { day ->
        files.newBuilder().addPathSegments("$day/").build()
    }

    /** @param isInHurry only a short look, because the archive did not work a moment ago and somebody else has the alerts too. */
    suspend fun bulletin(memory: Memory, isInHurry: Boolean = false): Answer<Bulletin> {
        if (!isInHurry) return byEitherWay { newestMap(memory) }
        return within(hurry) { byEitherWay(retries = 0) { newestMap(memory) } }
    }

    private suspend fun <T : Any> within(limit: Duration, question: suspend () -> T): T =
        withTimeoutOrNull(limit.toMillis()) { question() } ?: throw SocketTimeoutException("No answer from the archive")

    private suspend fun Way.newestMap(memory: Memory): Answer<Bulletin> {
        val folders = foldersOf(memory).filter { memory.map == null || it > memory.map }
        for ((index, folder) in folders.withIndex()) {
            if (folder in memory.withoutMap) continue
            val map = file(folder, "CDP_CARTE_EXTERNE.json") ?: continue
            val withoutMap = folders.take(index).filter(::isComplete).toSet()
            return Answer(parseBulletin(json, map), Memory(folder, withoutMap, memory.texts))
        }
        return Answer(null, memory.copy(withoutMap = memory.withoutMap + folders.filter(::isComplete)))
    }

    /** The newest texts that belong to the last map. Often there are none. */
    suspend fun texts(memory: Memory): Answer<BulletinTexts> = within(longestForTexts) { byEitherWay { newestTexts(memory) } }

    private suspend fun Way.newestTexts(memory: Memory): Answer<BulletinTexts> {
        val first = memory.map ?: return Answer(null, memory)
        val folders = foldersOf(memory).filter { it >= first && (memory.texts == null || it > memory.texts) }
        for (folder in folders) {
            val texts = file(folder, "CDP_TEXTES_VIGILANCE.json") ?: continue
            return Answer(parseBulletinTexts(json, texts), memory.copy(texts = folder))
        }
        return Answer(null, memory.copy(texts = folders.firstOrNull(::isComplete) ?: memory.texts))
    }

    /** The list and the files always come by the same way. Otherwise a file could be missing only because its way is broken. */
    private suspend fun <T> byEitherWay(retries: Int = 1, question: suspend Way.() -> T): T = try {
        store.with(retries).question()
    } catch (_: IOException) {
        page.with(retries).question()
    }

    /** @param retries few, because there is another way, and then another source. An alert should not wait for a broken one. */
    private inner class Way(val files: HttpUrl, private val retries: Int = 0, private val listAddress: Way.(day: String) -> HttpUrl) {
        fun with(retries: Int) = Way(files, retries, listAddress)

        /** The newest first. After midnight the last bulletin is still in the folder of the day before. */
        suspend fun foldersOf(memory: Memory): List<String> {
            val today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate()
            val days = if (memory.map?.startsWith(DAY.format(today)) == true) listOf(today) else listOf(today, today.minusDays(1))
            return days.map(DAY::format).flatMap { day ->
                val list = answer(listAddress(day)).orEmpty()
                FOLDER.findAll(list).map { "$day/${it.groupValues[1]}" }.sortedDescending()
            }
        }

        /** Null when it is not there. */
        suspend fun file(folder: String, name: String): String? = answer(files.newBuilder().addPathSegments("$folder/$name").build())

        private suspend fun answer(url: HttpUrl): String? = try {
            http.get(url, retries = retries).text
        } catch (e: HttpStatusException) {
            if (e.status == NOT_FOUND && url.querySize == 0) null else throw e
        }
    }

    /** Right after the publication a file can still be on its way. Then it is asked for again. */
    private fun isComplete(folder: String): Boolean =
        LocalDateTime.parse(folder, FOLDER_TIME).toInstant(ZoneOffset.UTC) < clock.instant() - Duration.ofMinutes(30)

    private companion object {
        const val NOT_FOUND = 404
        const val PRODUCT = "vigilance/metropole"
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu/MM/dd")
        val FOLDER_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu/MM/dd/HHmmss")

        /** In both kinds of list: ".../150017/<" in the store, ".../150017/" and a quote on the page. */
        val FOLDER = Regex("/(\\d{6})/[\"<]")
    }
}
