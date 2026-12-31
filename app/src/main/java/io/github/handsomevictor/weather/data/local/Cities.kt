package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale

/** A larger city, with its name in both languages of the app. */
data class City(
    /** The number of GeoNames, which Open-Meteo uses as well. Null when it is not known. */
    val geonamesId: Long?,
    val english: String,
    /** Its names in the languages of the country, as "München" and "서울". Only for finding it. */
    val others: List<String>,
    val chinese: String,
    val countryCode: String,
    /** Only where people need it to know which city is meant. */
    val region: String?,
    val chineseRegion: String?,
    /** As exact as it is in the list. */
    val exact: GeoPoint,
) {
    val point: GridPoint = GridPoint.of(exact.latitude, exact.longitude)
}

/**
 * The cities that the app knows without a connection, the largest one first. Of cities with the same name, the best known one is first.
 * tools/cities/build.py has made the list.
 * It is read when somebody asks for the first time.
 */
class Cities(private val open: () -> InputStream) {
    /** @param exact cities with this name. @param similar cities with a longer name. */
    data class Found(val exact: List<City> = emptyList(), val similar: List<City> = emptyList())

    /** With arrays, because every letter that somebody types goes through all of them. */
    private class Entry(val city: City) {
        val names = (listOf(city.english, city.chinese) + city.others).map { it.folded() }.toTypedArray()

        /** "Rio de Janeiro" is also found as "Janeiro". */
        val laterWords = (listOf(city.english) + city.others).flatMap { name ->
            name.indices.filter { it > 0 && !name[it - 1].isLetterOrDigit() && name[it].isLetterOrDigit() }.map { name.substring(it).folded() }
        }.toTypedArray()
    }

    private val entries: List<Entry> by lazy {
        open().bufferedReader().useLines { lines -> lines.map { Entry(city(it)) }.toList() }
    }

    /** Reads the list now, so that the first letter of a search does not wait for it. */
    suspend fun prepare() {
        withContext(Dispatchers.Default) { entries }
    }

    /** All of them, the largest one first. */
    suspend fun all(): List<City> = withContext(Dispatchers.Default) { entries.map { it.city } }

    /**
     * At most [most] cities, the largest ones first. Names that begin with the text come before those where a later word does.
     *
     * @param texts one name, written in different ways.
     */
    suspend fun search(texts: List<String>, most: Int): Found = withContext(Dispatchers.Default) {
        val wanted = texts.map { it.folded() }.filter { it.isNotEmpty() }.distinct().toTypedArray()
        if (wanted.isEmpty()) return@withContext Found()
        // "北京市" is in the list as "北京".
        val whole = wanted + wanted.filter { it.length > 2 && it.last() in CHINESE_ENDINGS }.map { it.dropLast(1) }
        fun Array<String>.beginLikeIt() = any { name -> wanted.any { name.startsWith(it) } }
        val (exact, begins, contains) = List(3) { mutableListOf<City>() }
        for (entry in entries) {
            when {
                entry.names.any { it in whole } -> exact += entry.city
                entry.names.beginLikeIt() -> begins += entry.city
                entry.laterWords.beginLikeIt() -> contains += entry.city
            }
        }
        Found(exact.take(most), (begins + contains).take(most - minOf(exact.size, most)))
    }

    /** The city that has this name in any of its languages, when it is at this place. */
    suspend fun named(name: String, near: GridPoint): City? = withContext(Dispatchers.Default) {
        val wanted = name.folded()
        if (wanted.isEmpty()) null else entries.firstOrNull { wanted in it.names && it.city.point.distanceKm(near) < SAME_CITY_KM }?.city
    }

    suspend fun numbered(geonamesId: Long): City? = withContext(Dispatchers.Default) {
        entries.firstOrNull { it.city.geonamesId == geonamesId }?.city
    }

    private fun city(line: String): City {
        val column = line.split('\t')
        return City(
            geonamesId = column[0].toLongOrNull(),
            english = column[1],
            others = column[2].split('|').filter { it.isNotEmpty() },
            chinese = column[3],
            countryCode = column[4],
            region = column[5].ifEmpty { null },
            chineseRegion = column[6].ifEmpty { null },
            exact = GeoPoint(column[7].toDouble(), column[8].toDouble()),
        )
    }

    private companion object {
        /** The middle of a large city can be far from its edge. */
        const val SAME_CITY_KM = 50.0
        const val CHINESE_ENDINGS = "市县区镇"
    }
}

/** For comparing names: small letters without accents, spaces and signs. "Saint-Étienne" becomes "saintetienne". */
internal fun String.folded(): String = buildString {
    // An accent becomes a sign of its own behind its letter.
    for (letter in Normalizer.normalize(this@folded, Normalizer.Form.NFD).lowercase(Locale.ROOT)) {
        when (letter) {
            'ł' -> append('l')
            'đ', 'ð' -> append('d')
            'ø' -> append('o')
            'ß' -> append("ss")
            'æ' -> append("ae")
            'œ' -> append("oe")
            'þ' -> append("th")
            'ı' -> append('i')
            'ħ' -> append('h')
            // The apostrophe in "Līhuʻe" counts as a letter, but nobody types it.
            else -> if (letter.isLetterOrDigit() && letter.category != CharCategory.MODIFIER_LETTER) append(letter)
        }
    }
}
