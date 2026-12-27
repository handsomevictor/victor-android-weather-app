package io.github.handsomevictor.weather.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

/** Mobile data usually counts the data, Wi-Fi does not. */
enum class Connection { None, Metered, Unmetered }

/** The connection now, and every change. */
fun Context.connection(): Flow<Connection> = callbackFlow {
    val manager = getSystemService(ConnectivityManager::class.java)
    fun kindOf(capabilities: NetworkCapabilities?) = when (capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
        null -> Connection.None
        true -> Connection.Unmetered
        false -> Connection.Metered
    }
    trySend(kindOf(manager.getNetworkCapabilities(manager.activeNetwork)))
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(kindOf(capabilities))
        }

        override fun onLost(network: Network) {
            trySend(Connection.None)
        }
    }
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}.conflate().distinctUntilChanged()
