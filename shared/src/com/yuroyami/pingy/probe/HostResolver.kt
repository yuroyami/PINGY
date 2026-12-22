package com.yuroyami.pingy.probe

/**
 * Looks up host names away from the probe loop, one lookup at a time for each name.
 *
 * A lookup can hang for a minute, and nothing can stop it. It only holds its own thread.
 * Every function here runs on the loop. [background] runs a blocking call on another thread, and
 * [onLoop] brings its result back.
 */
internal class HostResolver(
    private val net: ProbeNet,
    private val background: (() -> Unit) -> Unit,
    private val onLoop: ((nowUs: Long) -> Unit) -> Unit,
    private val onAnswer: (host: String, addresses: List<String>, nowUs: Long) -> Unit,
) {
    private class Lookups {
        var running = 0
        var newest = 0

        /** True when the running lookup asked the DNS of a network that the device left. */
        var isStale = false
    }

    private val lookupsByName = HashMap<String, Lookups>()

    /** Starts a lookup, or joins the one that runs. A stale one gets one fresh lookup beside it. */
    fun lookUp(name: String) {
        val lookups = lookupsByName.getOrPut(name) { Lookups() }
        if (lookups.running > 0 && (!lookups.isStale || lookups.running >= 2)) return
        lookups.isStale = false
        lookups.running++
        val id = ++lookups.newest
        background {
            val addresses = try {
                net.resolve(name)
            } catch (_: Throwable) {
                emptyList()
            }
            onLoop { nowUs ->
                if (--lookups.running == 0) lookupsByName.remove(name)
                // Only the newest lookup knows the DNS of the current network.
                if (id == lookups.newest) onAnswer(name, addresses, nowUs)
            }
        }
    }

    fun networkChanged() {
        lookupsByName.values.forEach { it.isStale = true }
    }
}
