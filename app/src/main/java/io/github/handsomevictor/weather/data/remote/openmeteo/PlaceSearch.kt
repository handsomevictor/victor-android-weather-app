package io.github.handsomevictor.weather.data.remote.openmeteo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

data class FoundPlace(
    val name: String,
    /** Region or province. */
    val region: String?,
    val country: String?,
    val countryCode: String?,
    /** Null when only the forecast will tell it. */
    val timezone: String?,
    val point: GridPoint,
    /** The number of this place at GeoNames, the same in every language. */
    val geonamesId: Long? = null,
    /** In which language the name, the region and the country are written: "zh". */
    val language: String = "",
    /**
     * The position before it was rounded, when it is known. Only to look on the phone in which French department it lies: this is never
     * saved with the place and never sent.
     */
    val exact: GeoPoint? = null,
) {
    /** Different for all places that look different in a list. */
    val key: String get() = "$name, $region, $country, ${point.id}"
}

fun placeSearchUrl(base: HttpUrl, name: String, language: String): HttpUrl = base.newBuilder()
    .addPathSegments("v1/search")
    .addQueryParameter("name", name)
    .addQueryParameter("count", "10")
    .addQueryParameter("language", language)
    .addQueryParameter("format", "json")
    .build()

/** The same place in another language. */
fun placeUrl(base: HttpUrl, geonamesId: Long, language: String): HttpUrl = base.newBuilder()
    .addPathSegments("v1/get")
    .addQueryParameter("id", geonamesId.toString())
    .addQueryParameter("language", language)
    .build()

/** An empty list means that nothing was found. The API leaves out "results" in that case. */
fun parsePlaces(json: Json, text: String, language: String): List<FoundPlace> =
    json.decodeFromString<SearchDto>(text).results.mapNotNull { it.toPlace(language) }

/** The answer for [placeUrl]. */
fun parsePlace(json: Json, text: String, language: String): FoundPlace? = json.decodeFromString<PlaceDto>(text).toPlace(language)

@Serializable
private class SearchDto(val results: List<PlaceDto> = emptyList())

@Serializable
private class PlaceDto(
    val id: Long? = null,
    val name: String? = null,
    @SerialName("admin1") val region: String? = null,
    val country: String? = null,
    @SerialName("country_code") val countryCode: String? = null,
    val timezone: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    fun toPlace(language: String): FoundPlace? {
        if (name.isNullOrBlank() || latitude == null || longitude == null) return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return FoundPlace(
            name = name,
            region = region?.takeIf { it != name },
            country = country,
            countryCode = countryCode,
            timezone = timezone,
            point = GridPoint.of(latitude, longitude),
            geonamesId = id,
            language = language,
            exact = GeoPoint(latitude, longitude),
        )
    }
}
