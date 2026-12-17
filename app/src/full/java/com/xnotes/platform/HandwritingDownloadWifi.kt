package com.xnotes.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Watch Wi-Fi while ML Kit is waiting for or downloading the model. */
internal fun handwritingDownloadWifi(context: Context): Flow<Boolean> = callbackFlow {
    val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
    val validated = mutableSetOf<Network>()
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                validated.add(network)
            } else {
                validated.remove(network)
            }
            trySend(validated.isNotEmpty())
        }

        override fun onLost(network: Network) {
            validated.remove(network)
            trySend(validated.isNotEmpty())
        }
    }
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
    trySend(false)
    manager.registerNetworkCallback(request, callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
