package io.github.handsomevictor.weather.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Uses only the location service of Android, so it works with and without Google Play Services.
 * The app asks for the approximate position only, a more exact one would not change the forecast.
 */
class SystemLocationSource(private val context: Context) : LocationSource {
    private val manager = context.getSystemService(LocationManager::class.java)

    override fun isAllowed() = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    override suspend fun locate(background: Boolean): Position? {
        if (!isAllowed() || !manager.isLocationEnabled) return null
        // Android would give nothing after a long wait. The caller uses the last place then.
        if (background && context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val last = lastKnown()
        // With the approximate permission, Android gives no newer position within 10 minutes.
        if (last != null && last.age() <= if (background) 2.hours else 10.minutes) return last.toPosition()

        // GPS last: it needs a view of the sky and the most energy. On GrapheneOS it can be the only one.
        val providers = listOf(
            LocationManager.FUSED_PROVIDER to 5.seconds,
            LocationManager.NETWORK_PROVIDER to 4.seconds,
            LocationManager.GPS_PROVIDER to 20.seconds,
        )
        for ((provider, timeout) in providers) {
            if (!manager.hasProvider(provider) || !manager.isProviderEnabled(provider)) continue
            withTimeoutOrNull(timeout) { ask(provider, timeout) }?.let { return it.toPosition() }
        }
        return last?.toPosition()
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? = manager.getProviders(true)
        .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        .maxByOrNull { it.elapsedRealtimeNanos }

    @SuppressLint("MissingPermission")
    private suspend fun ask(provider: String, timeout: Duration): Location? = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        val request = LocationRequest.Builder(0)
            .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
            .setDurationMillis(timeout.inWholeMilliseconds)
            .build()
        try {
            manager.getCurrentLocation(provider, request, signal, Runnable::run) { continuation.resume(it) }
        } catch (_: SecurityException) {
            // The permission was taken away a moment ago.
            continuation.resume(null)
        }
    }

    private fun Location.age(): Duration = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos).nanoseconds
    private fun Location.toPosition() = Position(GridPoint.of(latitude, longitude), if (hasAccuracy()) accuracy / 1000.0 else 2.0)
}
