package io.github.handsomevictor.weather.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.textLanguage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

/** The place name service of the phone. Phones without Google services often have none. */
class SystemPlaceNames(private val context: Context) : PlaceNames {
    override suspend fun nameOf(point: GridPoint): PlaceName? {
        if (!Geocoder.isPresent()) return null
        val address = withTimeoutOrNull(5.seconds) { ask(point) } ?: return null
        val name = address.locality ?: address.subAdminArea ?: address.adminArea ?: return null
        return PlaceName(name, address.adminArea?.takeIf { it != name }, address.countryName, address.countryCode)
    }

    private suspend fun ask(point: GridPoint): Address? = suspendCancellableCoroutine { continuation ->
        Geocoder(context, context.textLanguage()).getFromLocation(
            point.latitude, point.longitude, 1,
            object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) = continuation.resume(addresses.firstOrNull())
                override fun onError(errorMessage: String?) = continuation.resume(null)
            },
        )
    }
}
