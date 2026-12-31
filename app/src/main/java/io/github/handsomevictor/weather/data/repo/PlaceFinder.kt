package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.local.City
import io.github.handsomevictor.weather.data.local.GeocodeDao
import io.github.handsomevictor.weather.data.local.GeocodeRow
import io.github.handsomevictor.weather.data.local.Towns
import io.github.handsomevictor.weather.data.local.folded
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.remote.openmeteo.parsePlace
import io.github.handsomevictor.weather.data.remote.openmeteo.parsePlaces
import io.github.handsomevictor.weather.data.remote.openmeteo.placeSearchUrl
import io.github.handsomevictor.weather.data.remote.openmeteo.placeUrl
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.Clock
import java.time.Instant
import java.util.Locale

/**
 * Finds places by their name. The app knows the larger cities itself, with their Chinese names, many of which
 * Open-Meteo does not have. Open-Meteo knows all the others, down to the villages.
 *
 * @param simplified writes a Chinese text in simplified letters. Open-Meteo has many names only in traditional ones: "千葉縣". A phone can
 *   change more than that, so the text is always looked for as it was typed, too.
 */
class PlaceFinder(
    private val cities: Cities,
    private val towns: Towns,
    private val geocodes: GeocodeDao,
    private val http: LimitedHttp,
    private val url: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    private val simplified: (String) -> String,
) {
    /** To be called when a page with a search opens. */
    suspend fun prepare() = cities.prepare()

    /**
     * The cities that the app knows itself. That takes a few milliseconds and no connection.
     *
     * @param before what was found for an earlier text. What still fits stays, so that the list does not flicker while the
     *   user goes on typing.
     */
    suspend fun known(text: String, locale: Locale, before: List<FoundPlace> = emptyList()): List<FoundPlace> {
        val query = text.trim()
        if (query.isTooShort()) return emptyList()
        val ways = query.ways()
        return together(ways, locale, before.filter { place -> ways.any { place.name.folded().startsWith(it.folded()) } })
    }

    /** The cities that the app knows, and what Open-Meteo finds. Throws an IOException when it does not answer. */
    suspend fun search(text: String, locale: Locale): List<FoundPlace> {
        val query = text.trim()
        if (query.length < 2) return known(query, locale)
        // Chinese names are only found when the answer is to be in Chinese, too.
        val language = if (query.hasChinese()) CHINESE else locale.language
        val ways = query.ways()
        val found = ways.flatMap { ask(it.lowercase(Locale.ROOT), language) }
        return together(ways, locale, found.map { it.withKnownName(locale) ?: it.inSimplifiedLetters() })
    }

    /** "臺北" is also "台北". Everything else is written in one way. */
    private fun String.ways(): List<String> = if (hasChinese()) listOf(this, simplified(this)).distinct() else listOf(this)

    /** A place that has another name in this language. Null when nobody knows it, or when the app would have to [ask] for it. */
    suspend fun translated(name: String, geonamesId: Long?, point: GridPoint, locale: Locale, ask: Boolean): FoundPlace? {
        val city = geonamesId?.let { cities.numbered(it) } ?: cities.named(name, point)
        if (city != null) return city.found(locale)
        if (geonamesId == null || !ask) return null
        return parsePlace(json, http.get(placeUrl(url, geonamesId, locale.language)).text, locale.language)?.inSimplifiedLetters()
    }

    /** The name of the town where this is, or of the nearest one. The app knows it itself: it takes no connection, and nobody learns the position. */
    suspend fun nearestTown(point: GridPoint, locale: Locale): String? =
        towns.nearest(point)?.run { chinese?.takeIf { locale.language == CHINESE }?.let(simplified) ?: name }

    /** Places that have exactly this name come first, among them those that the app knows. */
    private suspend fun together(ways: List<String>, locale: Locale, others: List<FoundPlace>): List<FoundPlace> {
        val cities = cities.search(ways, MOST_KNOWN)
        val exact = cities.exact.map { it.found(locale) }
        val similar = cities.similar.map { it.found(locale) }
        val (same, rest) = others.filter { other -> (exact + similar).none { it.isSameCity(other) } }
            .partition { place -> ways.any { place.name.folded() == it.folded() } }
        return (exact + same + similar + rest).distinctBy { it.key }
    }

    private suspend fun ask(query: String, language: String): List<FoundPlace> {
        val saved = geocodes.get(query, language)
        if (saved != null && CacheLifetime.Geocode.isFresh(Instant.ofEpochSecond(saved.fetchedAt), clock.instant())) {
            return parsePlaces(json, saved.json, language)
        }
        val response = http.get(placeSearchUrl(url, query, language))
        val found = parsePlaces(json, response.text, language)
        val now = clock.instant()
        geocodes.deleteOlderThan((now - CacheLifetime.Geocode.duration).epochSecond)
        geocodes.put(GeocodeRow(query, language, now.epochSecond, response.text))
        return found
    }

    /** The answer is in Chinese when only the text was. And the Chinese names of the app are better. */
    private suspend fun FoundPlace.withKnownName(locale: Locale): FoundPlace? = geonamesId?.let { cities.numbered(it) }?.found(locale)

    private fun FoundPlace.inSimplifiedLetters(): FoundPlace =
        if (language == CHINESE) copy(name = simplified(name), region = region?.let(simplified)) else this

    private fun FoundPlace.isSameCity(other: FoundPlace): Boolean = when {
        geonamesId != null && geonamesId == other.geonamesId -> true
        countryCode != other.countryCode || point.distanceKm(other.point) > SAME_CITY_KM -> false
        else -> name.folded() == other.name.folded()
    }

    private companion object {
        /** So many that the others are still near. */
        const val MOST_KNOWN = 8
        const val SAME_CITY_KM = 25.0
    }
}

internal const val CHINESE = "zh"

/** The city in one of the two languages of the app. For every other language it is the English name. */
internal fun City.found(locale: Locale): FoundPlace {
    val isChinese = locale.language == CHINESE
    val name = if (isChinese) chinese else english
    return FoundPlace(
        name = name,
        region = if (isChinese) chineseRegion else region,
        country = Locale.Builder().setRegion(countryCode).build().getDisplayCountry(locale).takeIf { it != name },
        countryCode = countryCode,
        timezone = null,
        point = point,
        geonamesId = geonamesId,
        language = locale.language,
        exact = exact,
    )
}

/** One Chinese letter says a lot, one Latin letter nothing. */
private fun String.isTooShort() = length < 2 && !hasChinese()

private fun String.hasChinese() = any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
