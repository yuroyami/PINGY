package com.yuroyami.pingy.probe

import com.yuroyami.pingy.native.icmp.probe_source_address
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.Network.nw_interface_get_name
import platform.Network.nw_path_enumerate_interfaces
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_t
import platform.darwin.dispatch_queue_create

// The monitor also reports changes that do not matter, so the interface and the addresses decide.
internal actual fun defaultNetworks(): Flow<DefaultNetwork?> = callbackFlow {
    val monitor = nw_path_monitor_create()
    nw_path_monitor_set_queue(monitor, dispatch_queue_create("com.yuroyami.pingy.network", null))
    nw_path_monitor_set_update_handler(monitor) { path ->
        val hasNetwork = nw_path_get_status(path) == nw_path_status_satisfied
        val _ = trySend(if (hasNetwork) DefaultNetwork(preferredInterface(path), sourceAddresses()) else null)
    }
    nw_path_monitor_start(monitor)
    awaitClose { nw_path_monitor_cancel(monitor) }
}

/** The name of the interface that the system prefers, such as `en0` for Wi-Fi. */
private fun preferredInterface(path: nw_path_t): String {
    var name = ""
    nw_path_enumerate_interfaces(path) { candidate ->
        name = nw_interface_get_name(candidate)?.toKString().orEmpty()
        // The preferred one comes first, so stop here.
        false
    }
    return name
}

/** The IPv4 and the IPv6 address that packets to the internet come from. */
private fun sourceAddresses(): Set<String> = listOf(0, 1).mapNotNullTo(HashSet()) { v6 ->
    val text = ByteArray(64)
    val found = text.usePinned { probe_source_address(v6, it.addressOf(0), text.size) }
    if (found == 0) null else text.decodeToString(0, text.indexOf(0))
}
