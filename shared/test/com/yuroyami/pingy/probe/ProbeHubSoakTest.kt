package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.utils.PowerState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Random trouble on virtual time. The seeds are fixed, so a failure repeats. */
class ProbeHubSoakTest {

    @Test
    fun random_trouble_breaks_no_rule() {
        for (seed in 0 until 40) soak(seed)
    }

    private fun soak(seed: Int) {
        val random = Random(seed)
        val rig = HubRig()
        val net = rig.net
        var refusedAsDown = 0
        fun error() = listOf(0, 0, 0, FakeNet.BUSY, FakeNet.HOST_DOWN, FakeNet.NO_ROUTE, FakeNet.DENIED, FakeNet.DEAD, 1).random(random)

        val targets = List(4) { rig.add(if (it % 2 == 0) "host$it.example" else "192.0.2.$it", intervalMs = listOf(0L, 300, 2_000).random(random)) }
        repeat(150) { step ->
            when (random.nextInt(12)) {
                0 -> error().let { errno -> net.sendError = { if (errno == FakeNet.HOST_DOWN) refusedAsDown++; errno } }
                1 -> error().let { errno -> net.openError = { errno } }
                2, 3 -> { net.sendError = { 0 }; net.openError = { 0 } }
                4 -> listOf(null, 20_000L, 120_000L, 900_000L, 2_990_000L, 3_500_000L).random(random).let { rtt -> net.rttUs = { rtt } }
                5 -> List(random.nextInt(4)) { "192.0.2.${random.nextInt(5)}" }.distinct().let { found -> net.dns = { found } }
                6 -> net.stallUs = listOf(400_000L, 990_000L, 5_000_000L, 3_600_000_000L).random(random)
                7 -> rig.hub.networkChanged()
                8 -> rig.hub.setForeground(random.nextBoolean())
                9 -> targets.random(random).setActive(random.nextInt(3) > 0)
                10 -> net.power = PowerState.entries.random(random)
                11 -> {
                    rig.holdLookups = random.nextBoolean()
                    net.sent.lastOrNull { it.socket.isOpen }?.let { net.deliver(it, ProbeNet.LOST, detail = error().toLong()) }
                }
            }
            rig.runFor(random.nextLong(1, 2_000))
            val where = "seed $seed, step $step"
            assertTrue(net.openSockets.size <= 2 * targets.size, "$where: ${net.openSockets.size} sockets")
            for (target in targets) {
                val samples = target.samples
                assertTrue(samples.zipWithNext().all { (a, b) -> a.sentAtUs <= b.sentAtUs }, "$where: out of order")
                val oldest = samples.firstOrNull { it.kind == PingKind.PENDING } ?: continue
                assertTrue(net.nowUs - oldest.sentAtUs <= Pacing.TIMEOUT_US, "$where: a probe without an outcome")
            }
        }

        rig.hub.setForeground(true)
        targets.forEach { it.setActive(true) }
        net.stallUs = 0
        net.sendError = { 0 }
        net.openError = { 0 }
        net.rttUs = { 20_000 }
        net.dns = { listOf("192.0.2.9") }
        rig.holdLookups = false
        rig.runFor(15_000)
        for (target in targets) assertEquals(ProbePhase.PROBING, target.status.value.phase, "seed $seed: ${target.host} did not recover")

        val removed = targets.map { it.remove() }
        rig.runFor(1)
        assertTrue(removed.all { it.isCompleted })
        assertEquals(emptyList(), net.openSockets, "seed $seed")
        val probes = targets.sumOf { target -> target.samples.count { it.kind != PingKind.LOCAL_FAULT && it.kind != PingKind.UNOBSERVED } }
        assertEquals(net.sent.size + refusedAsDown, probes, "seed $seed: one sample for each probe")
        assertEquals(0, targets.sumOf { it.samples.count(PingKind.PENDING) }, "seed $seed")
    }
}
