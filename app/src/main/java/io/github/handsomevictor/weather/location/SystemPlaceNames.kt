package io.github.handsomevictor.weather.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.core.textLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Whoever knows the names of places on this phone. */
internal interface AddressService {
    /** False when nobody does. Then it does not have to be asked. */
    fun isPresent(): Boolean

    /** @param onAnswer gets the addresses, the best one first, or null when there was a problem. */
    fun ask(point: GridPoint, onAnswer: (List<Address>?) -> Unit)
}

/**
 * The name of a town from the service of the phone. Android has one door for all of them: behind it is Google on most phones, the service of
 * GrapheneOS where the user has switched that on, or nobody. So this never looks at the maker of the phone or the name of the system.
 */
internal class SystemPlaceNames(
    private val service: AddressService, private val patience: Duration = 5.seconds, private val pause: Duration = 1.seconds,
) : PlaceNames {
    constructor(context: Context) : this(AndroidAddressService(context))

    override suspend fun nameOf(point: GridPoint): PlaceName? {
        // It is another app, so anything can go wrong. Without a name there is still the list of the app.
        if (!runCatching { service.isPresent() }.getOrDefault(false)) return null
        val addresses = withTimeoutOrNull(patience) { ask(point) ?: askAgain(point) }.orEmpty().filter { it.isNear(point) }
        // The first address can be a field or a road without a town.
        for (part in listOf(Address::getLocality, Address::getSubAdminArea, Address::getAdminArea)) for (address in addresses) {
            val name = part(address).asName() ?: continue
            return PlaceName(name, address.adminArea.asName()?.takeIf { it != name }, address.countryName.asName(), address.countryCode.asCode())
        }
        return null
    }

    /** After a start of the phone, the service of Google says that there is a problem, and answers a moment later. */
    private suspend fun askAgain(point: GridPoint): List<Address>? {
        delay(pause)
        return ask(point)
    }

    private suspend fun ask(point: GridPoint): List<Address>? = suspendCancellableCoroutine { continuation ->
        // A service can answer twice, or when nobody waits any more.
        val onAnswer = { addresses: List<Address>? -> synchronized(continuation) { if (continuation.isActive) continuation.resume(addresses) } }
        runCatching { service.ask(point, onAnswer) }.onFailure { onAnswer(null) }
    }

    /** An answer without a position is believed. */
    private fun Address.isNear(point: GridPoint) =
        !hasLatitude() || !hasLongitude() || runCatching { GridPoint.of(latitude, longitude).distanceKm(point) <= SAME_PLACE_KM }.getOrDefault(false)

    private fun String?.asName(): String? = this?.trim()?.takeIf { name -> name.any { it.isLetter() } }

    private fun String?.asCode(): String? = this?.trim()?.uppercase(Locale.ROOT)?.takeIf { code -> code.length == 2 && code.all { it in 'A'..'Z' } }

    private companion object {
        const val SAME_PLACE_KM = 50.0
    }
}

private class AndroidAddressService(private val context: Context) : AddressService {
    override fun isPresent() = Geocoder.isPresent()

    override fun ask(point: GridPoint, onAnswer: (List<Address>?) -> Unit) {
        Geocoder(context, context.textLanguage()).getFromLocation(
            point.latitude, point.longitude, MOST_ADDRESSES,
            object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) = onAnswer(addresses)
                override fun onError(errorMessage: String?) = onAnswer(null)
            },
        )
    }

    private companion object {
        const val MOST_ADDRESSES = 5
    }
}
