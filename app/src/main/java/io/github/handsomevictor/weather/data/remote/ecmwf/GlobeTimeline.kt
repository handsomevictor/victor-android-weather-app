package io.github.handsomevictor.weather.data.remote.ecmwf

import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * All times that the globe can show: the six days before the start of this forecast, and the six days after it. There is one picture
 * every three hours, which is the shortest step of the open data.
 *
 * What is over comes from the first hours of the forecasts of that time. The names say so, so a picture that is on the phone since then is
 * not loaded again, and it never changes. The list follows from the start of the forecast alone. So it is also complete when only
 * the source with fewer pictures has answered: the others have the rest, now or later.
 */
internal fun GlobeForecast.withAllTimes(): GlobeForecast = copy(
    layers = layers.mapValues { (layer, pictures) ->
        // The amount of rain is for the three hours after its time, so it ends one step earlier.
        val last = if (layer == GlobeLayer.Precipitation) LAST_STEP - BETWEEN_STEPS else LAST_STEP
        val all = (-LAST_STEP..last step BETWEEN_STEPS).map { hours ->
            // Back to the last start at or before that time.
            val start = if (hours >= 0) 0 else Math.floorDiv(hours, BETWEEN_RUNS) * BETWEEN_RUNS
            GlobeFrame(run + hours(hours), globeFileName(layer, run + hours(start), hours - start))
        }
        pictures.copy(frames = (pictures.frames + all).distinctBy { it.valid }.sortedBy { it.valid })
    },
)

/** The same name as in tools/globe/build.py: what is on the picture, the start of the forecast and the hours after it. */
internal fun globeFileName(layer: GlobeLayer, run: Instant, hours: Int) =
    "${layer.prefix}_${NAME.format(run.atZone(ZoneOffset.UTC))}_${hours.toString().padStart(3, '0')}.png"

internal val GlobeLayer.prefix get() = when (this) {
    GlobeLayer.Temperature -> "t2m"
    GlobeLayer.Precipitation -> "precip"
}

/** In hours. */
internal const val BETWEEN_RUNS = 6
internal const val BETWEEN_STEPS = 3

/** Every forecast goes at least so far. */
internal const val LAST_STEP = 144

private val NAME = DateTimeFormatter.ofPattern("yyyyMMddHH")
private fun hours(count: Int) = Duration.ofHours(count.toLong())
