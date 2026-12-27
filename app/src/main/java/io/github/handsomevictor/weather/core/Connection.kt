package io.github.handsomevictor.weather.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** False when Android itself says that there is no network at all. True says nothing about how good it is. */
fun Context.hasNetwork(): Boolean = getSystemService(ConnectivityManager::class.java).activeNetwork != null

/** Emits when there is a network again after there was none. */
fun Context.reconnections(): Flow<Unit> = callbackFlow {
    val manager = getSystemService(ConnectivityManager::class.java)
    var connected = manager.activeNetwork != null
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!connected) trySend(Unit)
            connected = true
        }

        override fun onLost(network: Network) {
            connected = false
        }
    }
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}
