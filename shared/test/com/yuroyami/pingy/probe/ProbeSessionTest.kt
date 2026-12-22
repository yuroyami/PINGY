package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.utils.PowerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The parts of a session that need a token or a socket of a certain kind. [ProbeHubTest] covers the rest. */
class ProbeSessionTest {
    private val net = FakeNet().apply { rttUs = { null } }
    private val history = PingHistory()

    private fun session(firstToken: Int, intervalMs: Long = 100) =
        ProbeSession("192.0.2.1", ProbeSettings(intervalMs, 32), history, net, firstToken)

    private fun ProbeSession.sendAt(nowUs: Long): FakeNet.Sent {
        net.nowUs = nowUs
        send(nowUs, PowerState.NORMAL)
        return net.sent.last()
    }

    @Test
    fun tokens_go_past_the_end_of_an_int() {
        val session = session(firstToken = Int.MAX_VALUE - 1)
        session.start(0)
        val probes = List(5) { session.sendAt(it * 100_000L) }
        assertEquals(listOf(Int.MAX_VALUE - 1, Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE + 1, Int.MIN_VALUE + 2), probes.map { it.token })

        val link = session.link!!
        for (probe in probes.drop(1)) session.onReply(link, probe.token, probe.atUs + 7, probe.atUs + 9, PowerState.NORMAL)
        assertEquals(listOf(0, 7, 7, 7, 7), history.samples().map { it.outcome.rttUs })
        session.reap(3_000_000)
        assertEquals(PingKind.TIMEOUT, history.samples().first().kind)
        assertEquals(1, history.samples().count(PingKind.TIMEOUT))
    }

    @Test
    fun a_short_quote_finds_its_probe_across_a_16_bit_wrap() {
        val session = session(firstToken = 0x1FFFE)
        session.start(0)
        repeat(4) { session.sendAt(it * 100_000L) }
        session.onUnreachable(session.link!!, 0xFFFF, complete = false)
        session.onUnreachable(session.link!!, 0x0001, complete = false)
        session.onUnreachable(session.link!!, 0x0002, complete = false)
        assertEquals(listOf(false, true, false, true), history.samples().map { it.outcome.isUnreachable })
    }

    @Test
    fun one_lost_probe_among_fast_replies_blocks_nothing() {
        val session = session(firstToken = 1, intervalMs = 10)
        session.start(0)
        for (i in 0 until 300) {
            val probe = session.sendAt(i * 10_000L)
            if (i > 0) session.onReply(session.link!!, probe.token, probe.atUs + 1_000, probe.atUs + 1_000, PowerState.NORMAL)
        }
        assertEquals(300, net.sent.size)
        assertEquals(299, history.samples().count(PingKind.REPLY))
    }

    @Test
    fun a_reply_to_another_socket_or_an_old_token_is_ignored() {
        val session = session(firstToken = 1)
        session.start(0)
        val probe = session.sendAt(0)
        val stranger = ProbeSession.Link(fd = 9, address = "192.0.2.1")
        session.onReply(stranger, probe.token, 10, 10, PowerState.NORMAL)
        session.onReply(session.link!!, probe.token - 512, 10, 10, PowerState.NORMAL)
        session.onReply(session.link!!, probe.token + 512, 10, 10, PowerState.NORMAL)
        assertEquals(listOf(PingKind.PENDING), history.samples().map { it.kind })
    }

    /** DNS servers shuffle their answers, and a shuffle is no reason to leave an address that works. */
    @Test
    fun another_order_of_the_same_addresses_changes_nothing_while_the_target_answers() {
        val session = ProbeSession("name.example", ProbeSettings(1_000, 32), history, net)
        session.start(0)
        session.onAddresses(listOf("192.0.2.1", "192.0.2.2"), 0)
        for (second in 0..4L) session.sendAt(second * 1_000_000)
        // Five losses, so the session asks DNS. The target answers again before DNS does.
        session.reap(31_000_000)
        val probe = session.sendAt(31_000_000)
        session.onReply(session.link!!, probe.token, probe.atUs + 7, probe.atUs + 9, PowerState.NORMAL)
        val link = session.link
        session.onAddresses(listOf("192.0.2.2", "192.0.2.1"), 32_000_000)
        assertEquals(link, session.link)
        assertEquals("192.0.2.1", session.link?.address)
    }

    @Test
    fun a_stamp_before_the_send_falls_back_to_the_read_moment() {
        val session = session(firstToken = 1)
        session.start(0)
        val probe = session.sendAt(1_000_000)
        session.onReply(session.link!!, probe.token, arrivedUs = 900_000, nowUs = 1_030_000, power = PowerState.NORMAL)
        assertEquals(30_000, history.samples().single().outcome.rttUs)
    }

    @Test
    fun no_more_than_64_probes_wait_for_an_answer() {
        val session = session(firstToken = 1, intervalMs = 10)
        session.start(0)
        for (i in 0 until 200) session.sendAt(i * 10_000L)
        assertEquals(Pacing.MAX_IN_AIR, net.sent.size)
    }

    @Test
    fun every_socket_has_its_own_nonce() {
        val session = session(firstToken = 1)
        session.start(0)
        val first = session.sendAt(0)
        session.networkChanged(50_000)
        val second = session.sendAt(100_000)
        assertNotEquals(first.nonce, second.nonce)
        assertEquals(first.token + 1, second.token)
        // The first socket stays open for its probe, and closes with the outcome.
        assertEquals(2, net.openSockets.size)
        session.onReply(session.oldLink!!, first.token, 120_000, 120_000, PowerState.NORMAL)
        assertNull(session.oldLink)
        assertEquals(1, net.openSockets.size)
        assertEquals(120_000, history.samples().first().outcome.rttUs)
    }
}
