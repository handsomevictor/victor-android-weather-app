package io.github.handsomevictor.weather.data.remote.ecmwf

import io.github.handsomevictor.weather.core.OnlyOnce
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.globe.FoundForecast
import io.github.handsomevictor.weather.data.remote.globe.GlobeSource
import io.github.handsomevictor.weather.data.remote.globe.writeGlobeManifest
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl

/**
 * Makes the pictures of the globe on the phone, from the open data of ECMWF. Of each file of 100 MB, it only loads the 0.3 MB that it needs,
 * or 1.4 to 1.8 MB for a picture with more detail. docs/api-notes.md describes the files.
 *
 * @param address ends with a slash. There are exact copies of the files at other addresses. They come some minutes later, and stay there
 * for years instead of four days.
 */
class EcmwfGlobe(
    private val http: LimitedHttp, private val address: HttpUrl, private val json: Json, private val computation: CoroutineDispatcher,
) : GlobeSource {
    override val knowsNewest get() = true

    /** Where the fields are in the file of one step. */
    @Serializable
    private class Entry(val param: String, @SerialName("_offset") val offset: Long, @SerialName("_length") val length: Int)

    private class Step(val run: Instant, val hours: Int, val grid: EcmwfGrid) {
        val name get() = "$run $hours $grid"
    }

    private class Parts(val layer: GlobeLayer, val run: Instant, val hours: Int, val grid: EcmwfGrid)

    /** Every step of the twelve days has one for both layers. */
    private val entries = Remembered<List<Entry>>(150)

    /** The amount at the end of three hours is also the one at the start of the next three. Some pictures are made at the same time. */
    private val amounts = Remembered<ByteArray>(6)
    private val detailedAmounts = Remembered<ByteArray>(2)

    override suspend fun newest(known: Instant?, now: Instant): FoundForecast? {
        for (run in runs(now).takeWhile { known == null || it > known }) {
            val published = try {
                // One byte is enough to know that it is there. A copy gets the steps one after the other, so this is the last one that is needed.
                http.stream(address(Step(run, LAST_STEP, EcmwfGrid.Whole), "index"), { headersOf("Range", "bytes=0-0") }, RETRIES) { it.headers.getInstant("Last-Modified") }
            } catch (e: HttpStatusException) {
                if (e.status == NOT_FOUND) continue else throw e
            }
            val forecast = forecast(run, published ?: now)
            return FoundForecast(forecast, writeGlobeManifest(json, forecast))
        }
        // The phone has the newest one. Without any, the files must be somewhere else now.
        return if (known != null && known >= now - OLDEST) null else throw HttpStatusException(NOT_FOUND)
    }

    override suspend fun picture(frame: GlobeFrame): ByteArray {
        val parts = parts(frame.file)
        val (run, grid) = parts.run to parts.grid
        val step = Step(run, parts.hours, grid)
        return when (parts.layer) {
            GlobeLayer.Temperature -> {
                val message = message(step, "2t")
                withContext(computation) { png(GlobePixels.temperature(readGrib(message, run, grid), grid), grid) }
            }
            GlobeLayer.Precipitation -> {
                val (before, after) = coroutineScope {
                    // Nothing has fallen yet at the start.
                    val before = if (step.hours == 0) null else async { amount(step) }
                    val after = amount(Step(run, step.hours + BETWEEN_STEPS, grid))
                    before?.await() to after
                }
                withContext(computation) {
                    png(GlobePixels.precipitation(before?.let { readGrib(it, run, grid) }, readGrib(after, run, grid), grid), grid)
                }
            }
        }
    }

    /** They come two hours after the others. Until then the forecast before has one for the same time. */
    override fun detailed(frame: GlobeFrame): List<GlobeFrame> {
        val parts = parts(frame.file)
        return listOf(0, BETWEEN_RUNS).map { earlier ->
            GlobeFrame(frame.valid, DETAILED + globeFileName(parts.layer, parts.run - Duration.ofHours(earlier.toLong()), parts.hours + earlier))
        }
    }

    private fun png(pixels: ByteArray, grid: EcmwfGrid) = greyPng(pixels, grid.width, grid.height)

    private suspend fun amount(step: Step): ByteArray =
        (if (step.grid == EcmwfGrid.Detailed) detailedAmounts else amounts).get(step.name) { message(step, "tp") }

    private suspend fun message(step: Step, param: String): ByteArray {
        val entry = requireNotNull(entriesOf(step).find { it.param == param }) { "No $param" }
        // The largest so far has 1.8 MB.
        require(entry.length in 1..5_000_000) { "Impossible length" }
        val range = "bytes=${entry.offset}-${entry.offset + entry.length - 1}"
        return http.stream(address(step, "grib2"), { headersOf("Range", range) }, RETRIES) { response ->
            // Otherwise the whole file would come.
            require(response.code == PART) { "Not the part that was asked for" }
            response.body.bytes().also { require(it.size == entry.length) { "Not all of the part" } }
        }
    }

    private suspend fun entriesOf(step: Step): List<Entry> = entries.get(step.name) {
        val text = http.get(address(step, "index"), isKept = false, retries = RETRIES).text
        withContext(computation) {
            text.lineSequence().filter { it.isNotBlank() }.map { json.decodeFromString<Entry>(it) }.filter { it.param in PARAMS }.toList()
        }
    }

    private fun address(step: Step, ending: String): HttpUrl {
        val start = step.run.atZone(ZoneOffset.UTC)
        val (resolution, part) = when (step.grid) {
            EcmwfGrid.Whole -> "0p25" to ""
            EcmwfGrid.Detailed -> "0p1" to "-sfc"
        }
        val folder = "${DAY.format(start)}/${HOUR.format(start)}z/ifs/$resolution/oper"
        return address.newBuilder().addPathSegments("$folder/${DAY.format(start)}${HOUR.format(start)}0000-${step.hours}h-oper-fc$part.$ending").build()
    }

    /** The same list as the one from GitHub. [withAllTimes] adds the rest. */
    private fun forecast(run: Instant, published: Instant): GlobeForecast {
        fun frames(layer: GlobeLayer, last: Int) = (0..last step BETWEEN_STEPS).map { hours ->
            GlobeFrame(run + Duration.ofHours(hours.toLong()), globeFileName(layer, run, hours))
        }
        return GlobeForecast(
            run, published, ATTRIBUTION.replace("%d", run.atZone(ZoneOffset.UTC).year.toString()),
            mapOf(
                GlobeLayer.Temperature to GlobePictures(GlobePixels.TEMPERATURE, frames(GlobeLayer.Temperature, LAST_PUBLISHED)),
                GlobeLayer.Precipitation to GlobePictures(GlobePixels.PRECIPITATION, frames(GlobeLayer.Precipitation, LAST_PUBLISHED - BETWEEN_STEPS)),
            ),
        )
    }

    private fun parts(file: String): Parts {
        val (detailed, prefix, day, hour, step) = requireNotNull(FILE.matchEntire(file)) { "Not one of our names" }.destructured
        val run = LocalDate.parse(day, DAY).atTime(hour.toInt(), 0).toInstant(ZoneOffset.UTC)
        val grid = if (detailed.isEmpty()) EcmwfGrid.Whole else EcmwfGrid.Detailed
        return Parts(GlobeLayer.entries.first { it.prefix == prefix }, run, step.toInt(), grid)
    }

    companion object {
        /** The starts of the forecasts that can be there, the newest one first. */
        private fun runs(now: Instant): Sequence<Instant> {
            val possible = (now - PUBLISHED_AFTER).atZone(ZoneOffset.UTC)
            val newest = possible.truncatedTo(ChronoUnit.DAYS).plusHours((possible.hour / BETWEEN_RUNS * BETWEEN_RUNS).toLong()).toInstant()
            return generateSequence(newest) { it - Duration.ofHours(BETWEEN_RUNS.toLong()) }.takeWhile { it >= now - OLDEST }
        }

        /** Whether ECMWF can have a newer forecast than the one with this [run]. */
        fun canHaveNewer(run: Instant, now: Instant): Boolean = runs(now).firstOrNull()?.let { it > run } ?: true

        /** The shortest time so far was 6 hours and 27 minutes, always for the forecasts of 6 and 18 o'clock. The others need 7:34. */
        private val PUBLISHED_AFTER = Duration.ofMinutes(6 * 60 + 20)

        /** An older one says too little about the next days. */
        private val OLDEST = Duration.ofHours(36)

        /** In the list of tools/globe/build.py, in hours. */
        private const val LAST_PUBLISHED = 48
        private const val DETAILED = "detailed_"

        /** There is another source. */
        private const val RETRIES = 1
        private const val NOT_FOUND = 404
        private const val PART = 206
        private val PARAMS = setOf("2t", "tp")
        private val FILE = Regex("($DETAILED)?(t2m|precip)_(\\d{8})(\\d{2})_(\\d{3})\\.png")
        private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd")
        private val HOUR = DateTimeFormatter.ofPattern("HH")

        /** The words that https://apps.ecmwf.int/datasets/licences/general/ asks for, as in tools/globe/build.py. */
        private const val ATTRIBUTION = "Copyright © %d European Centre for Medium-Range Weather Forecasts (ECMWF). " +
            "This output is based on data and products of the European Centre for Medium-Range Weather Forecasts (ECMWF). " +
            "Source: www.ecmwf.int. " +
            "This data is published under a Creative Commons Attribution 4.0 International (CC BY 4.0). " +
            "https://creativecommons.org/licenses/by/4.0/ " +
            "ECMWF does not accept any liability whatsoever for any error or omission in the data, their availability, " +
            "or for any loss or damage arising from their use. " +
            "The data has been modified: averaged to pixels, rounded to 256 steps, and precipitation turned into amounts per 3 hours."
    }
}

/** The last answers. Who asks for the same thing at the same time gets the same answer. */
private class Remembered<T : Any>(private val most: Int) {
    private val onlyOnce = OnlyOnce()
    private val answers = object : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, T>) = size > most
    }

    suspend fun get(name: String, load: suspend () -> T): T = onlyOnce.run(name) {
        synchronized(answers) { answers[name] } ?: load().also { synchronized(answers) { answers[name] = it } }
    }
}
