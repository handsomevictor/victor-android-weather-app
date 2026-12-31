package io.github.handsomevictor.weather.data.remote.globe

import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/** The list of the pictures, made by tools/globe/build.py or by [writeGlobeManifest]. docs/api-notes.md describes it. */
@Serializable
private class ManifestJson(
    val schema: Int,
    val run: String,
    @SerialName("generated_at") val generatedAt: String,
    val layers: LayersJson,
    val attribution: String,
)

@Serializable
private class LayersJson(val t2m: LayerJson, val precip: LayerJson)

@Serializable
private class LayerJson(val min: Double, val max: Double, val scale: String, val frames: List<FrameJson>)

@Serializable
private class FrameJson(val valid: String, val file: String)

/** Throws a SerializationException, an IllegalArgumentException or a DateTimeException when the app cannot use it. */
fun parseGlobeManifest(json: Json, text: String): GlobeForecast {
    val manifest = json.decodeFromString<ManifestJson>(text)
    require(manifest.schema == SCHEMA) { "The pictures have a new format" }
    return GlobeForecast(
        run = Instant.parse(manifest.run),
        generatedAt = Instant.parse(manifest.generatedAt),
        attribution = manifest.attribution,
        layers = mapOf(
            GlobeLayer.Temperature to manifest.layers.t2m.toPictures(),
            GlobeLayer.Precipitation to manifest.layers.precip.toPictures(),
        ),
    )
}

/** The list of a forecast whose pictures the phone makes itself. */
internal fun writeGlobeManifest(json: Json, forecast: GlobeForecast): String {
    fun layer(layer: GlobeLayer) = forecast.layers.getValue(layer).run {
        LayerJson(scale.min, scale.max, if (scale.isLogarithmic) LOGARITHMIC else LINEAR, frames.map { FrameJson(it.valid.toString(), it.file) })
    }
    val layers = LayersJson(layer(GlobeLayer.Temperature), layer(GlobeLayer.Precipitation))
    return json.encodeToString(ManifestJson(SCHEMA, forecast.run.toString(), forecast.generatedAt.toString(), layers, forecast.attribution))
}

private fun LayerJson.toPictures(): GlobePictures {
    require(frames.isNotEmpty() && min < max && (scale == LINEAR || scale == LOGARITHMIC && min == 0.0)) { "The layer cannot be used" }
    return GlobePictures(
        GlobeScale(min, max, isLogarithmic = scale == LOGARITHMIC),
        frames.map {
            // The name is also that of a file on the phone, so it must not lead out of its folder.
            require(FILE.matches(it.file)) { "Not the name of a picture" }
            GlobeFrame(Instant.parse(it.valid), it.file)
        }.sortedBy { it.valid },
    )
}

private const val SCHEMA = 1
private const val LINEAR = "linear"
private const val LOGARITHMIC = "log"
private val FILE = Regex("[A-Za-z0-9_-]{1,80}\\.png")
