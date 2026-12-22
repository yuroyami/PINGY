package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.loggyw
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest

/**
 * How long the network must stay the same before a change counts.
 *
 * One move to another network arrives as a series of events. This wait and the slowest watcher together stay
 * below [Pacing.TIMEOUT_US], so the probes in the air at the change are not called lost.
 */
internal const val NETWORK_SETTLE_MS = 500L

/** The network that the system uses by default. [id] tells one from another, and [addresses] are its local ones. */
internal data class DefaultNetwork(val id: String, val addresses: Set<String>) {

    /** An address that went away changes nothing for the sockets on the other ones. */
    fun isNewAfter(old: DefaultNetwork?): Boolean =
        old == null || id != old.id || !old.addresses.containsAll(addresses)
}

/**
 * The default network of this device, first the current one, then every new state. Null means no network.
 *
 * It watches only while somebody collects it, and it never sends a packet.
 */
internal expect fun defaultNetworks(): Flow<DefaultNetwork?>

/**
 * Emits when the device moved to another network, also when a network comes back after none.
 *
 * The loss of the network is no change, because the probe loop sees that by itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<DefaultNetwork?>.changes(): Flow<Unit> = flow {
    var known: DefaultNetwork? = null
    var isFirst = true
    emitAll(
        distinctUntilChanged().transformLatest { network ->
            if (network != null && !isFirst) {
                delay(NETWORK_SETTLE_MS)
                if (network.isNewAfter(known)) emit(Unit)
            }
            isFirst = false
            known = network
        },
    )
}.catch { loggyw("The network cannot be watched: $it") }
