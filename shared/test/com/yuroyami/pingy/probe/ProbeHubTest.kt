package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.utils.PowerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val LITERAL = "192.0.2.1"
private const val NAME = "host.example"

/** The whole loop on virtual time. No test here sleeps or touches a real network. */
class ProbeHubTest {
    private val rig = HubRig()
    private val net = rig.net

    // ---------------------------------------------------------------- pace

    @Test
    fun the_automatic_rate_follows_the_replies() {
        net.rttUs = { 40_000 }
        rig.add(LITERAL)
        rig.runFor(5_000)
        assertEquals(setOf(50_000L), gaps(), "a reply after 40 ms, then the 10 ms floor")
    }

    @Test
    fun the_automatic_rate_waits_no_longer_than_250_ms_for_a_reply() {
        net.rttUs = { null }
        rig.add(LITERAL)
        rig.runFor(5_000)
        assertEquals(setOf(250_000L), gaps())
    }

    @Test
    fun an_unhappy_battery_slows_the_automatic_rate() {
        net.power = PowerState.CONSTRAINED
        rig.add(LITERAL)
        rig.runFor(5_000)
        assertEquals(setOf(220_000L), gaps(), "a reply after 20 ms, then the 200 ms floor")
    }

    @Test
    fun a_fixed_interval_does_not_follow_the_replies() {
        rig.add(LITERAL, intervalMs = 400)
        rig.runFor(5_000)
        assertEquals(setOf(400_000L), gaps())
    }

    @Test
    fun a_shorter_interval_takes_effect_at_once_and_sends_no_burst() {
        val target = rig.add(LITERAL, intervalMs = 60_000)
        rig.runFor(10_000)
        assertEquals(1, net.sent.size)
        target.update(ProbeSettings(intervalMs = 1_000, payloadBytes = 200))
        rig.runFor(1)
        assertEquals(2, net.sent.size, "the last probe is older than the new interval")
        assertEquals(200, net.sent.last().payloadBytes)
        rig.runFor(2_990)
        assertEquals(4, net.sent.size)
    }

    // ---------------------------------------------------------------- losses

    @Test
    fun silence_is_a_loss_after_the_timeout() {
        net.rttUs = { null }
        val target = rig.add(LITERAL, intervalMs = 1_000)
        rig.runFor(3_500)
        assertEquals(listOf(PingKind.TIMEOUT, PingKind.PENDING, PingKind.PENDING, PingKind.PENDING), target.samples.map { it.kind })
    }

    @Test
    fun a_host_that_is_down_is_a_loss_and_keeps_its_socket() {
        net.sendError = { FakeNet.HOST_DOWN }
        val target = rig.add(LITERAL)
        rig.runFor(10_000)
        val samples = target.samples
        assertTrue(samples.size in 39..41, "one loss every 250 ms, got ${samples.size}")
        assertTrue(samples.all { it.kind == PingKind.TIMEOUT && it.outcome.isUnreachable }, "$samples")
        assertEquals(1, net.sockets.size)
        assertEquals(ProbeStatus(ProbePhase.PROBING, LITERAL), target.status.value)
    }

    @Test
    fun an_icmp_error_settles_its_probe_as_unreachable() {
        net.rttUs = { null }
        val target = rig.add(LITERAL, intervalMs = 1_000)
        rig.runFor(2_500)
        val (first, second, third) = net.sent
        net.deliver(second, ProbeNet.UNREACHABLE, detail = 1L shl 16)
        net.deliver(third, ProbeNet.UNREACHABLE, token = third.token.toLong() and 0xFFFF)
        rig.runFor(100)
        assertEquals(first.atUs, target.samples[0].sentAtUs)
        assertEquals(PingKind.PENDING, target.samples[0].kind)
        assertTrue(target.samples[1].outcome.isUnreachable, "a complete quote")
        assertTrue(target.samples[2].outcome.isUnreachable, "a quote with 16 bits of the token")
    }

    @Test
    fun a_reply_that_comes_twice_or_too_late_changes_nothing() {
        net.rttUs = { null }
        val target = rig.add(LITERAL, intervalMs = 10_000)
        rig.runFor(100)
        val probe = net.sent.single()
        net.deliver(probe, ProbeNet.REPLY)
        net.deliver(probe, ProbeNet.REPLY, afterUs = 5_000)
        rig.runFor(9_950)
        assertEquals(100_000, target.samples[0].outcome.rttUs)

        net.deliver(net.sent.last(), ProbeNet.REPLY, afterUs = 3_100_000)
        rig.runFor(4_000)
        assertEquals(listOf(PingKind.REPLY, PingKind.TIMEOUT), target.samples.map { it.kind })
    }

    // ---------------------------------------------------------------- stalls and sleep

    @Test
    fun a_stall_does_not_turn_waiting_replies_into_losses() {
        net.rttUs = { 2_500_000 }
        val targets = List(20) { rig.add("192.0.2.${it + 1}", intervalMs = 40) }
        rig.runFor(10_000)
        // 0.9 s of replies wait for every target, which is more than one batch. The oldest probes are now older than the timeout.
        net.stallUs = 900_000
        rig.runFor(10_000)
        for (target in targets) {
            val kinds = target.samples.map { it.kind }.toSet()
            assertEquals(setOf(PingKind.REPLY, PingKind.PENDING), kinds, target.host)
            assertEquals(setOf(0, 2_500_000), target.samples.map { it.outcome.rttUs }.toSet())
        }
    }

    @Test
    fun sleep_is_a_gap_and_not_an_outage() {
        net.rttUs = { 500_000 }
        val target = rig.add(LITERAL, intervalMs = 200)
        rig.runFor(10_100)
        val beforeUs = net.nowUs
        net.stallUs = 3_600_000_000
        rig.runFor(1)
        val samples = target.samples
        val gap = samples.indexOfFirst { it.kind == PingKind.UNOBSERVED }
        assertEquals(1, samples.count(PingKind.UNOBSERVED))
        assertTrue(samples[gap].sentAtUs in beforeUs - 200_000..beforeUs, "the gap starts where the watching ended")
        assertTrue(samples[gap + 1].sentAtUs >= beforeUs + 3_600_000_000, "the next probe comes after the gap")
        assertEquals(0, samples.count(PingKind.TIMEOUT))
        assertEquals(0, samples.count(PingKind.INTERRUPTED), "these replies arrived in time and waited in the socket")
    }

    @Test
    fun a_probe_that_was_in_the_air_during_sleep_is_no_loss() {
        net.rttUs = { null }
        val target = rig.add(LITERAL, intervalMs = 1_000)
        rig.runFor(2_500)
        net.stallUs = 60_000_000
        rig.runFor(1)
        assertEquals(
            listOf(PingKind.INTERRUPTED, PingKind.INTERRUPTED, PingKind.INTERRUPTED, PingKind.UNOBSERVED, PingKind.PENDING),
            target.samples.map { it.kind },
        )
    }

    @Test
    fun an_idle_hub_never_looks_frozen() {
        val target = rig.add(LITERAL)
        rig.runFor(1_000)
        target.setActive(false)
        rig.runFor(600_000)
        target.setActive(true)
        rig.runFor(1_000)
        assertEquals(1, target.samples.count(PingKind.UNOBSERVED), "only the marker of the pause")
    }

    // ---------------------------------------------------------------- addresses

    @Test
    fun a_name_is_still_probed_while_dns_is_down() {
        val target = rig.add(NAME)
        rig.runFor(10_000)
        val outageUs = net.nowUs
        net.rttUs = { null }
        net.dns = { emptyList() }
        rig.runFor(120_000)

        val outage = target.samples.filter { it.sentAtUs >= outageUs }
        assertTrue(outage.size >= 4 * 120 - 5, "probing went on, got ${outage.size}")
        assertTrue(outage.last().sentAtUs >= net.nowUs - 250_000, "and never stopped")
        assertEquals(0, outage.count(PingKind.LOCAL_FAULT))
        assertEquals(0, outage.count(PingKind.INTERRUPTED))
        assertEquals(1, net.sockets.size)
        assertTrue(net.resolved.size in 2..6, "DNS was asked ${net.resolved.size} times")
        assertEquals(ProbeStatus(ProbePhase.PROBING, LITERAL), target.status.value)
    }

    @Test
    fun a_silent_address_is_never_looked_up() {
        net.rttUs = { null }
        val target = rig.add(LITERAL)
        rig.runFor(120_000)
        assertEquals(emptyList(), net.resolved)
        assertEquals(1, net.sockets.size)
        assertEquals(setOf(PingKind.TIMEOUT, PingKind.PENDING), target.samples.map { it.kind }.toSet())
    }

    @Test
    fun a_name_that_moved_is_followed_and_no_loss_is_forgotten() {
        val moved = "192.0.2.77"
        net.rttUs = { if (it == moved) 20_000 else null }
        val target = rig.add(NAME)
        rig.runFor(5_000)
        net.dns = { listOf(moved) }
        rig.runFor(60_000)

        assertEquals(moved, target.status.value.address)
        assertEquals(listOf(moved), net.openSockets.map { it.address })
        val old = net.sent.filter { it.socket.address == LITERAL }
        assertEquals(old.size, target.samples.count(PingKind.TIMEOUT), "every probe to the old address is a loss")
        assertEquals(0, target.samples.count(PingKind.INTERRUPTED))
        assertEquals(PingKind.REPLY, target.samples.last { it.kind != PingKind.PENDING }.kind)
    }

    @Test
    fun a_silent_address_makes_room_for_the_next_one_of_the_name() {
        val three = listOf("192.0.2.1", "192.0.2.2", "192.0.2.3")
        net.dns = { three }
        net.rttUs = { if (it == three.last()) 20_000 else null }
        val target = rig.add(NAME)
        rig.runFor(120_000)
        assertEquals(three, net.sockets.map { it.address }, "each address gets one turn, and the working one stays")
        assertEquals(three.last(), target.status.value.address)
        assertEquals(PingKind.REPLY, target.samples.last { it.kind != PingKind.PENDING }.kind)
        assertEquals(0, target.samples.count(PingKind.INTERRUPTED))
    }

    @Test
    fun a_silent_name_with_one_address_keeps_its_socket() {
        net.rttUs = { null }
        val target = rig.add(NAME)
        rig.runFor(120_000)
        assertTrue(net.resolved.size > 1)
        assertEquals(1, net.sockets.size)
        assertEquals(0, target.samples.count(PingKind.INTERRUPTED))
    }

    @Test
    fun ipv4_wins_and_ipv6_stands_in_when_ipv4_has_no_route() {
        net.dns = { listOf("2001:db8::1", LITERAL) }
        val target = rig.add(NAME)
        rig.runFor(1_000)
        assertEquals(LITERAL, target.status.value.address)

        net.openError = { if (':' in it) 0 else FakeNet.NO_ROUTE }
        rig.hub.networkChanged()
        rig.runFor(1_000)
        assertEquals("2001:db8::1", target.status.value.address)
        assertNull(target.status.value.fault)

        net.openError = { 0 }
        rig.hub.networkChanged()
        rig.runFor(1_000)
        assertEquals(LITERAL, target.status.value.address)
    }

    @Test
    fun an_unknown_name_is_one_fault_until_dns_answers() {
        net.dns = { emptyList() }
        val target = rig.add(NAME)
        rig.runFor(60_000)
        assertEquals(ProbeStatus(ProbePhase.RETRYING, null, ProbeFault(LocalFault.RESOLVE_FAILED)), target.status.value)
        assertEquals(listOf(PingKind.LOCAL_FAULT), target.samples.map { it.kind })
        assertTrue(net.resolved.size in 12..15, "1, 2, 4, then every 5 seconds, got ${net.resolved.size}")

        net.dns = { listOf(LITERAL) }
        rig.runFor(6_000)
        assertEquals(ProbeStatus(ProbePhase.PROBING, LITERAL), target.status.value)
    }

    @Test
    fun a_lookup_that_hangs_stops_nobody_else() {
        rig.holdLookups = true
        val stuck = rig.add(NAME)
        val other = rig.add(LITERAL)
        rig.runFor(1_000)
        assertEquals(ProbeStatus(ProbePhase.RESOLVING), stuck.status.value)
        rig.runFor(10_000)
        assertEquals(LocalFault.RESOLVE_FAILED, stuck.status.value.fault?.kind)
        assertEquals(1, stuck.samples.size, "one fault")
        assertEquals(1, rig.lookups.size, "one lookup, however long it takes")
        assertTrue(other.samples.count(PingKind.REPLY) > 300)

        rig.lookups.removeFirst()()
        rig.runFor(100)
        assertEquals(ProbeStatus(ProbePhase.PROBING, LITERAL), stuck.status.value)
    }

    @Test
    fun the_dns_of_the_new_network_wins() {
        rig.holdLookups = true
        val target = rig.add(NAME)
        rig.runFor(1_000)
        rig.hub.networkChanged()
        rig.hub.networkChanged()
        rig.runFor(1_000)
        assertEquals(2, rig.lookups.size, "one old lookup that hangs and one new lookup")

        net.dns = { listOf("198.51.100.1") }
        rig.lookups.removeLast()()
        rig.runFor(500)
        net.dns = { listOf(LITERAL) }
        rig.lookups.removeFirst()()
        rig.runFor(500)
        assertEquals("198.51.100.1", target.status.value.address, "the late answer of the old network is ignored")
    }

    // ---------------------------------------------------------------- trouble on this device

    @Test
    fun a_full_queue_costs_nothing_but_the_probes_that_did_not_leave() {
        net.rttUs = { 400_000 }
        val target = rig.add(NAME)
        rig.runFor(5_000)
        net.sendError = { FakeNet.BUSY }
        rig.runFor(2_000)
        net.sendError = { 0 }
        rig.runFor(5_000)
        assertEquals(1, net.sockets.size)
        assertEquals(1, net.resolved.size)
        assertEquals(setOf(PingKind.REPLY, PingKind.PENDING), target.samples.map { it.kind }.toSet())
        assertNull(target.status.value.fault)
    }

    @Test
    fun a_queue_that_stays_full_is_one_fault() {
        net.sendError = { FakeNet.BUSY }
        val target = rig.add(LITERAL)
        rig.runFor(30_000)
        assertEquals(ProbeFault(LocalFault.SEND_FAILED, FakeNet.BUSY), target.status.value.fault)
        assertEquals(listOf(PingKind.LOCAL_FAULT), target.samples.map { it.kind })
        assertEquals(1, net.sockets.size)
    }

    @Test
    fun a_lost_network_is_one_fault_and_no_loss() {
        net.rttUs = { 400_000 }
        val target = rig.add(NAME)
        rig.runFor(5_000)
        net.rttUs = { null }
        net.openError = { FakeNet.NO_ROUTE }
        net.sendError = { FakeNet.NO_ROUTE }
        rig.runFor(60_000)
        assertEquals(ProbePhase.RETRYING, target.status.value.phase)
        assertEquals(ProbeFault(LocalFault.SOCKET_OPEN_FAILED, FakeNet.NO_ROUTE), target.status.value.fault)
        assertEquals(1, target.samples.count(PingKind.LOCAL_FAULT))
        assertEquals(0, target.samples.count(PingKind.TIMEOUT))

        net.openError = { 0 }
        net.sendError = { 0 }
        net.rttUs = { 400_000 }
        rig.runFor(6_500)
        assertEquals(ProbeStatus(ProbePhase.PROBING, LITERAL), target.status.value, "back within one backoff")

        net.sendError = { FakeNet.NO_ROUTE }
        rig.runFor(5_000)
        assertEquals(2, target.samples.count(PingKind.LOCAL_FAULT), "a second episode")
        assertEquals(1, net.resolved.size, "the address was never dropped")
    }

    @Test
    fun a_system_that_refuses_is_asked_less_and_less() {
        var opens = 0
        net.openError = { opens++; FakeNet.DENIED }
        val target = rig.add(LITERAL)
        rig.runFor(60_000)
        assertEquals(ProbeFault(LocalFault.SOCKET_OPEN_FAILED, FakeNet.DENIED), target.status.value.fault)
        assertEquals(1, target.samples.size)
        assertTrue(opens in 12..16, "200 ms doubled up to 6.4 s, got $opens")
    }

    @Test
    fun a_dead_socket_is_replaced_at_once() {
        net.rttUs = { 400_000 }
        val target = rig.add(LITERAL)
        rig.runFor(5_000)
        net.sendError = { if (net.sockets.size == 1) FakeNet.DEAD else 0 }
        rig.runFor(1_000)
        assertEquals(2, net.sockets.size)
        assertEquals(1, net.openSockets.size)
        assertEquals(1, target.samples.count(PingKind.LOCAL_FAULT))
        assertTrue(target.samples.count(PingKind.INTERRUPTED) in 1..2, "the probes of the dead socket are no loss")
        assertEquals(ProbePhase.PROBING, target.status.value.phase)

        net.deliver(net.sent.last(), ProbeNet.LOST, detail = FakeNet.DEAD.toLong())
        rig.runFor(1_000)
        assertEquals(3, net.sockets.size)
        assertEquals(1, net.openSockets.size)
    }

    @Test
    fun a_network_change_opens_a_new_socket_and_blames_nobody() {
        net.rttUs = { 400_000 }
        val target = rig.add(LITERAL)
        rig.runFor(5_100)
        net.rttUs = { if (net.sockets.size == 1) null else 20_000 }
        rig.runFor(600)
        rig.hub.networkChanged()
        rig.runFor(5_000)
        assertEquals(2, net.sockets.size)
        assertEquals(1, net.openSockets.size)
        assertEquals(0, target.samples.count(PingKind.TIMEOUT))
        assertTrue(target.samples.count(PingKind.INTERRUPTED) > 0)
        assertNull(target.status.value.fault)
    }

    @Test
    fun one_broken_target_stops_nobody_else() {
        net.sendError = { if (it == "192.0.2.66") throw IllegalStateException("a bug") else 0 }
        val broken = rig.add("192.0.2.66")
        val other = rig.add(LITERAL)
        rig.runFor(20_000)
        assertEquals(ProbePhase.RETRYING, broken.status.value.phase)
        assertEquals(LocalFault.SOCKET_LOST, broken.status.value.fault?.kind)
        assertEquals(1, broken.samples.size)
        assertTrue(other.samples.count(PingKind.REPLY) > 600)

        net.sendError = { 0 }
        rig.runFor(7_000)
        assertEquals(ProbePhase.PROBING, broken.status.value.phase, "it comes back by itself")
        assertEquals(2, net.openSockets.size)
    }

    @Test
    fun a_device_without_icmp_says_so_and_costs_nothing() {
        net.available = false
        val target = rig.add(LITERAL)
        val name = rig.add(NAME)
        rig.runFor(60_000)
        assertEquals(ProbePhase.UNSUPPORTED, target.status.value.phase)
        assertEquals(LocalFault.UNSUPPORTED_PLATFORM, name.status.value.fault?.kind)
        assertEquals(1, target.samples.size)
        assertEquals(0, net.waits)
        assertEquals(emptyList(), net.resolved)
    }

    // ---------------------------------------------------------------- start and stop

    @Test
    fun a_stop_during_open_leaves_no_socket_behind() {
        lateinit var target: ProbeHandle
        net.onOpen = { target.remove() }
        target = rig.add(LITERAL)
        rig.runFor(1_000)
        assertEquals(1, net.sockets.size)
        assertEquals(emptyList(), net.openSockets)
    }

    @Test
    fun the_background_closes_every_socket_and_keeps_every_choice() {
        val running = rig.add(LITERAL)
        val paused = rig.add("192.0.2.2")
        rig.runFor(1_000)
        paused.setActive(false)
        rig.runFor(1_000)

        val stopped = rig.hub.setForeground(false)
        assertFalse(stopped.isCompleted)
        rig.runFor(1)
        assertTrue(stopped.isCompleted)
        assertEquals(emptyList(), net.openSockets)
        val sentBefore = net.sent.size
        val waitsBefore = net.waits
        rig.runFor(60_000)
        assertEquals(sentBefore, net.sent.size)
        assertEquals(waitsBefore, net.waits, "the loop holds no thread in the background")
        assertEquals(ProbePhase.PAUSED, running.status.value.phase)

        rig.hub.setForeground(true)
        rig.runFor(1_000)
        assertEquals(ProbePhase.PROBING, running.status.value.phase)
        assertEquals(ProbePhase.PAUSED, paused.status.value.phase, "the user paused this one")
    }

    @Test
    fun a_return_on_another_network_opens_one_socket_and_ignores_the_old_dns() {
        rig.holdLookups = true
        val target = rig.add(NAME)
        rig.runFor(100)
        rig.hub.setForeground(false)
        rig.runFor(100)
        rig.hub.setForeground(true)
        rig.runFor(100)
        assertEquals(2, rig.lookups.size, "the lookup of the old network still runs")

        net.dns = { listOf("198.51.100.1") }
        rig.lookups.removeLast()()
        rig.runFor(500)
        net.dns = { listOf(LITERAL) }
        rig.lookups.removeFirst()()
        rig.runFor(500)
        assertEquals("198.51.100.1", target.status.value.address)
        assertEquals(1, net.sockets.size)
    }

    @Test
    fun a_return_on_a_network_with_ipv4_leaves_ipv6() {
        net.dns = { listOf(LITERAL, "2001:db8::1") }
        net.openError = { if (':' in it) 0 else FakeNet.NO_ROUTE }
        val target = rig.add(NAME)
        rig.runFor(1_000)
        assertEquals("2001:db8::1", target.status.value.address)
        rig.hub.setForeground(false)
        rig.runFor(100)
        net.openError = { 0 }
        rig.hub.setForeground(true)
        rig.runFor(1_000)
        assertEquals(LITERAL, target.status.value.address)
        assertEquals(2, net.sockets.size)
    }

    @Test
    fun a_second_report_of_the_foreground_asks_nobody_again() {
        rig.holdLookups = true
        rig.add(NAME)
        rig.runFor(100)
        rig.hub.setForeground(true)
        rig.runFor(100)
        assertEquals(1, rig.lookups.size)
    }

    @Test
    fun a_choice_made_in_the_background_counts() {
        val target = rig.add(LITERAL, active = false)
        rig.hub.setForeground(false)
        rig.runFor(100)
        target.setActive(true)
        rig.runFor(1_000)
        assertEquals(0, net.sent.size)
        rig.hub.setForeground(true)
        rig.runFor(1_000)
        assertTrue(net.sent.isNotEmpty())
    }

    @Test
    fun the_last_of_many_quick_changes_wins() {
        val target = rig.add(LITERAL)
        rig.runFor(1_000)
        repeat(5) {
            target.setActive(false)
            target.setActive(true)
            rig.hub.setForeground(false)
            rig.hub.setForeground(true)
        }
        rig.runFor(1_000)
        assertEquals(ProbePhase.PROBING, target.status.value.phase)
        assertEquals(1, net.openSockets.size)
        assertEquals(0, target.samples.count(PingKind.TIMEOUT))
    }

    @Test
    fun a_pause_is_marked_and_shows_no_fault() {
        net.openError = { FakeNet.DENIED }
        val target = rig.add(LITERAL)
        rig.runFor(1_000)
        target.setActive(false)
        rig.runFor(1_000)
        assertEquals(ProbeStatus(ProbePhase.PAUSED, LITERAL), target.status.value)
        assertEquals(PingKind.UNOBSERVED, target.samples.last().kind)
    }

    @Test
    fun a_removed_target_stays_removed() {
        val target = rig.add(LITERAL)
        rig.runFor(1_000)
        val removed = target.remove()
        target.setActive(true)
        rig.runFor(1_000)
        assertTrue(removed.isCompleted)
        assertEquals(emptyList(), net.openSockets)
        assertEquals(ProbePhase.PAUSED, target.status.value.phase)
    }

    private fun gaps(): Set<Long> = net.sent.zipWithNext { a, b -> b.atUs - a.atUs }.toSet()
}
