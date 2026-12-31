package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Immutable
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.ifCurrent
import io.github.handsomevictor.weather.domain.temperatureAt
import io.github.handsomevictor.weather.ui.weather.WeatherPage
import java.time.Instant
import java.time.ZoneId

/** Everything on the page except the pictures and what the user has just chosen. */
@Immutable
internal data class GlobeState(
    /** Null when there is none on the phone. */
    val forecast: GlobeForecast?,
    /** Why the last look for a new forecast has brought nothing. */
    val problem: FailureReason?,
    val places: List<GlobePlace>,
    val now: Instant,
    /** Null when the page updates itself. */
    val update: GlobeUpdate? = null,
) {
    val isLoading get() = forecast == null && problem == null && (update == null || update == GlobeUpdate.Running)

    /** Then the card only says so. It has no time and no colours. */
    val hasOnlyProblem get() = forecast == null && !isLoading

    /** The user is in the middle. Without any place, the time zone of the phone tells at least the right side of the Earth. */
    fun home(zone: ZoneId): GlobeCamera {
        val place = places.firstOrNull()?.point
            ?: GeoPoint(HOME_LATITUDE, zone.rules.getStandardOffset(now).totalSeconds / SECONDS_PER_DEGREE)
        return GlobeCamera(place.latitude, place.longitude)
    }

    private companion object {
        /** Most people live at about this latitude. */
        const val HOME_LATITUDE = 25.0
        const val SECONDS_PER_DEGREE = 240.0
    }
}

/** What the page says when the user decides when it is updated. */
internal enum class GlobeUpdate {
    Possible, Running,

    /** The user has just asked, and there is nothing newer. */
    Newest,
}

/** A saved place with the temperatures that the phone knows already. Nothing is loaded for the globe. */
@Immutable
internal data class GlobePlace(
    /** Empty when the name of the current location is not known. */
    val name: String,
    val isCurrentLocation: Boolean,
    val point: GeoPoint,
    /** The same number as on the weather page. In Celsius. */
    private val temperatureNow: Double?,
    private val temperatures: Map<Instant, Double>,
) {
    /** @param time null for now. */
    fun temperatureAt(time: Instant?): Double? = if (time == null) temperatureNow else temperatures[time]
}

internal fun globePlace(place: Place, weather: PlaceWeather?, now: Instant) = GlobePlace(
    name = place.name,
    isCurrentLocation = place.isCurrentLocation,
    point = GeoPoint(place.point.latitude, place.point.longitude),
    temperatureNow = weather?.forecast?.temperatureAt(now, weather.current?.conditions?.ifCurrent(now)),
    temperatures = weather?.forecast?.hours.orEmpty().mapNotNull { hour -> hour.temperature?.let { hour.time to it } }.toMap(),
)

/** What the sheet says about the place that the user has tapped. */
@Immutable
internal data class GlobePointState(
    val point: GeoPoint,
    val name: PointName,
    /** Null until it is loaded. */
    val weather: WeatherPage?,
    val problem: FailureReason?,
    /** Null until the database has answered. */
    val saving: Saving?,
)

/** The name takes a moment, and many phones have no service for it. */
@Immutable
internal sealed interface PointName {
    data object Unknown : PointName
    data object Searching : PointName
    data class Known(val name: String, val country: String?) : PointName
    data object CurrentLocation : PointName
}

/** Whether the tapped place is one of the places of the user. */
internal enum class Saving { Possible, Running, Saved, TooMany }
