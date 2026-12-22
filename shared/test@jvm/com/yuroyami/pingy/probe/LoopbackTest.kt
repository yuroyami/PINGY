package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.PingKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real library on the loopback address. The waits are the real `poll`, and nothing sleeps. */
class LoopbackTest {
    private val net = platformProbeNet()

    /** Linux can forbid ICMP sockets, and a host can run without IPv6. */
    private fun canPing(address: String): Boolean {
        val fd = if (net.available) net.open(address) else -1
        if (fd >= 0) net.close(fd) else println("LoopbackTest: no ICMP socket for $address here ($fd)")
        return fd >= 0
    }

    private fun probe(address: String) {
        val hub = ProbeHub(net, background = { it() })
        val target = hub.add(address, ProbeSettings(intervalMs = 10, payloadBytes = 480), active = true)
        var turns = 0
        while (target.samples.count(PingKind.REPLY) < 20 && turns++ < 200) hub.turn()
        val removed = target.remove()
        hub.turn()

        assertTrue(removed.isCompleted)
        val replies = target.samples.filter { it.kind == PingKind.REPLY }
        assertEquals(20, replies.size, "${target.status.value} after $turns turns: ${target.samples}")
        assertTrue(replies.all { it.outcome.rttUs in 0..1_000_000 }, "$replies")
    }

    @Test
    fun ipv4_loopback_answers() {
        if (canPing("127.0.0.1")) probe("127.0.0.1")
    }

    @Test
    fun ipv6_loopback_answers() {
        if (canPing("::1")) probe("::1")
    }

    @Test
    fun a_numeric_host_resolves_to_itself() {
        if (!net.available) return
        assertEquals(listOf("127.0.0.1"), net.resolve("127.0.0.1"))
        assertEquals(listOf("::1"), net.resolve("::1"))
    }

    @Test
    fun a_command_ends_a_long_wait() = runBlocking<Unit> {
        if (!canPing("127.0.0.1")) return@runBlocking
        val hub = systemProbeHub()
        val target = hub.add("127.0.0.1", ProbeSettings(intervalMs = 600_000, payloadBytes = 32), active = true)
        // The loop now waits up to 15 seconds for the next probe.
        withTimeout(5_000) { hub.setForeground(true).join() }
        withTimeout(5_000) { target.remove().join() }
        assertEquals(ProbePhase.PAUSED, target.status.value.phase)
    }
}
