package com.yuroyami.pingy.probe

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import com.yuroyami.pingy.utils.pingyAppContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal actual fun defaultNetworks(): Flow<DefaultNetwork?> = callbackFlow {
    val manager = pingyAppContext.getSystemService(ConnectivityManager::class.java)
    // The first callback is the current network. Without a network it is the next one, whenever that arrives.
    if (manager.activeNetwork == null) {
        val _ = trySend(null)
    }

    val callback = object : ConnectivityManager.NetworkCallback() {
        // Android calls this for every new default network too. Signal strength and data limits do not come here.
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            val addresses = link.linkAddresses.mapNotNullTo(HashSet()) { it.address.hostAddress }
            val _ = trySend(DefaultNetwork(network.networkHandle.toString(), addresses))
        }

        override fun onLost(network: Network) {
            val _ = trySend(null)
        }
    }
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}
