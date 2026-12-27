package io.github.handsomevictor.weather.data.remote.meteofrance

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.domain.StationObservation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl
import java.time.DateTimeException
import java.time.Instant
import kotlin.math.roundToInt

/** Always with "v2". The path without a version is v1, which will be switched off. */
fun stationListUrl(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegments("DPObs/v2/liste-stations").build()

fun observationUrl(base: HttpUrl, stationId: String): HttpUrl = base.newBuilder()
    .addPathSegments("DPObs/v2/station/infrahoraire-6m")
    .addQueryParameter("id_station", stationId)
    .addQueryParameter("format", "geojson")
    .build()

data class Station(
    /** 8 digits as text, the leading zero counts. */
    val id: String,
    val name: String,
    val point: GridPoint,
)

/** Reads the station list, a CSV file with semicolons. Lines that make no sense are skipped. */
fun parseStations(csv: String): List<Station> {
    val lines = csv.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.map { it.split(';') }.iterator()
    if (!lines.hasNext()) return emptyList()
    val header = lines.next().map { it.trim().lowercase() }
    val id = header.indexOf("id_station")
    val name = header.indexOf("nom_usuel")
    val latitude = header.indexOf("latitude")
    val longitude = header.indexOf("longitude")
    if (minOf(id, name, latitude, longitude) < 0) return emptyList()
    return lines.asSequence().mapNotNull { cells ->
        val lat = cells.getOrNull(latitude)?.trim()?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
        val lon = cells.getOrNull(longitude)?.trim()?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
        val number = cells.getOrNull(id)?.trim()?.takeIf { text -> text.length in 7..8 && text.all(Char::isDigit) }
        if (lat == null || lon == null || number == null) return@mapNotNull null
        Station(number.padStart(8, '0'), cells[name].trim(), GridPoint.of(lat, lon))
    }.toList()
}

/**
 * Reads the newest 6 minute observation. The API documents a plain list of features, but says
 * "geojson", so a FeatureCollection is accepted too. Units become those of the app.
 */
fun parseObservation(json: Json, text: String, station: Station, distanceKm: Double): StationObservation? {
    val root = json.parseToJsonElement(text)
    val features = when (root) {
        is JsonArray -> root
        is JsonObject -> root["features"] as? JsonArray ?: listOf(root)
        else -> emptyList()
    }
    return features.mapNotNull { feature ->
        val values = (feature as? JsonObject)?.let { it["properties"] as? JsonObject ?: it } ?: return@mapNotNull null
        // Only this one says when it was measured. The other times are about the database.
        val time = values["validity_time"].text()?.let {
            try {
                Instant.parse(it)
            } catch (_: DateTimeException) {
                null
            }
        } ?: return@mapNotNull null
        StationObservation(
            stationId = station.id,
            stationName = station.name,
            distanceKm = distanceKm,
            time = time,
            temperature = values.number("t", 170.0..340.0)?.minus(273.15),
            windSpeed = values.number("ff", 0.0..140.0)?.times(3.6),
            windDirection = values.number("dd", 0.0..360.0)?.roundToInt(),
            // Version 1 of the API called it "fxi10".
            windGusts = (values.number("raf10", 0.0..140.0) ?: values.number("fxi10", 0.0..140.0))?.times(3.6),
            humidity = values.number("u", 0.0..100.0)?.roundToInt(),
            precipitation = values.number("rr_per", 0.0..200.0),
            pressure = values.number("pmer", 80_000.0..110_000.0)?.div(100),
        )
    }.maxByOrNull { it.time }
}

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

private fun JsonObject.number(name: String, range: ClosedFloatingPointRange<Double>): Double? =
    (this[name] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in range }
