package io.github.handsomevictor.weather.domain.globe

import java.time.Duration
import java.time.Instant
import kotlin.math.expm1
import kotlin.math.floor
import kotlin.math.ln1p

enum class GlobeLayer { Temperature, Precipitation }

/**
 * One picture of the whole Earth.
 *
 * @param valid the moment of the temperature, or the start of the three hours of the precipitation.
 */
data class GlobeFrame(val valid: Instant, val file: String)

/** What a pixel of the pictures of one layer means. */
data class GlobeScale(val min: Double, val max: Double, val isLogarithmic: Boolean) {
    /** @param share of the largest pixel, from 0 to 1. */
    fun valueAt(share: Double): Double = if (isLogarithmic) expm1(share * ln1p(max)) else min + (max - min) * share

    fun shareOf(value: Double): Double = (if (isLogarithmic) ln1p(value) / ln1p(max) else (value - min) / (max - min)).coerceIn(0.0, 1.0)
}

data class GlobePictures(val scale: GlobeScale, val frames: List<GlobeFrame>) {
    /** Where a moment is in the row of pictures: 2.5 is in the middle between the third and the fourth. In seconds since 1970. */
    fun positionAt(seconds: Double): Double {
        val after = frames.indexOfFirst { it.valid.epochSecond > seconds }
        if (after == -1) return frames.lastIndex.toDouble()
        if (after == 0) return 0.0
        val start = frames[after - 1].valid.epochSecond
        return after - 1 + (seconds - start) / (frames[after].valid.epochSecond - start)
    }

    fun secondsAt(position: Double): Double {
        val before = floor(position).toInt().coerceIn(frames.indices)
        val start = frames[before].valid.epochSecond.toDouble()
        val end = frames.getOrNull(before + 1)?.valid?.epochSecond ?: return start
        return start + (end - start) * (position - before).coerceIn(0.0, 1.0)
    }

    /**
     * The picture for this moment. Between two pictures of the temperature it is the nearer one. A picture of the precipitation is for
     * the whole time until the next one.
     */
    fun indexAt(time: Instant, layer: GlobeLayer): Int = when (layer) {
        GlobeLayer.Temperature -> frames.indices.minBy { Duration.between(frames[it].valid, time).abs() }
        GlobeLayer.Precipitation -> frames.indexOfLast { it.valid <= time }.coerceAtLeast(0)
    }
}

/** One run of the forecast: which pictures there are, and where they come from. */
data class GlobeForecast(
    val run: Instant,
    val generatedAt: Instant,
    /** The complete wording that ECMWF asks for. */
    val attribution: String,
    val layers: Map<GlobeLayer, GlobePictures>,
) {
    /** The two days after the start are loaded without a question. The rest only when somebody looks at it. */
    fun isSoon(frame: GlobeFrame): Boolean = frame.valid >= run && frame.valid <= run + SOON

    /** A new run comes every six hours. After a day something is wrong at the source. */
    fun isOld(now: Instant): Boolean = Duration.between(generatedAt, now) > OLD_AFTER

    private companion object {
        val OLD_AFTER: Duration = Duration.ofHours(24)
        val SOON: Duration = Duration.ofHours(48)
    }
}
