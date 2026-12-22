package com.yuroyami.pingy.probe

import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.nio.channels.DatagramChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** Java has no event for a network change, so the desktop asks at this pace. */
internal const val NETWORK_CHECK_MS = 2_000L

// Addresses for documentation. Nobody has them, so the way to them is the way to the internet.
private val farAway = listOf("192.0.2.1", "2001:db8::1").map { InetSocketAddress(InetAddress.getByName(it), 9) }

internal actual fun defaultNetworks(): Flow<DefaultNetwork?> = flow {
    while (true) {
        val addresses = farAway.mapNotNullTo(HashSet(), ::sourceAddress)
        // The source address is all that Java tells about the default network.
        emit(if (addresses.isEmpty()) null else DefaultNetwork("default", addresses))
        delay(NETWORK_CHECK_MS)
    }
}.flowOn(Dispatchers.IO)

/**
 * The local address that a packet to [target] would come from, or null when there is no way to it.
 *
 * To connect a UDP socket only asks the routing table. No packet leaves.
 */
internal fun sourceAddress(target: InetSocketAddress): String? = try {
    val family = if (target.address is Inet6Address) StandardProtocolFamily.INET6 else StandardProtocolFamily.INET
    DatagramChannel.open(family).use { socket ->
        (socket.connect(target).localAddress as InetSocketAddress).address.hostAddress
    }
} catch (_: IOException) {
    null
} catch (_: UnsupportedOperationException) {
    // This computer has IPv6 switched off.
    null
}
