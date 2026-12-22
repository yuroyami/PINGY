package com.yuroyami.pingy.ui.panel

import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.probe.Pacing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The numbers under the graph. Each sample is `ageMs to outcome`, oldest first. */
class PanelStatsTest {

    @Test
    fun an_empty_window_has_no_numbers() = assertEquals(PanelStats.EMPTY, stats())

    @Test
    fun an_unreachable_host_is_a_loss() {
        val stats = stats(900L to reply(10), 600L to Outcome.UNREACHABLE, 300L to reply(20))
        assertEquals(3, stats.sent)
        assertEquals(1, stats.lost)
        assertEquals(100f / 3, stats.lossPercent)
        assertEquals(300f / 900 * 100, assertNotNull(stats.gonePercent), 0.01f)
        assertNull(stats.jitter, "a loss stands between the two replies")
    }

    @Test
    fun a_timeout_is_a_loss_and_a_reply_is_not() {
        val stats = stats(900L to reply(10), 600L to Outcome.TIMEOUT, 300L to reply(20))
        assertEquals(3 to 1, stats.sent to stats.lost)
    }

    @Test
    fun a_fault_on_this_device_is_not_a_loss() {
        val stats = stats(
            900L to Outcome.fault(LocalFault.RESOLVE_FAILED, 0),
            600L to Outcome.fault(LocalFault.SEND_FAILED, 65),
            300L to reply(12),
        )
        assertEquals(1 to 0, stats.sent to stats.lost)
        assertEquals(2, stats.faults)
        assertEquals(0f, stats.gonePercent)
    }

    @Test
    fun interrupted_and_waiting_probes_are_neither_sent_nor_lost() {
        val stats = stats(
            900L to reply(10), 700L to Outcome.INTERRUPTED, 500L to reply(20), 300L to Outcome.PENDING,
        )
        assertEquals(2 to 0, stats.sent to stats.lost)
        assertEquals(1 to 1, stats.interrupted to stats.waiting)
    }

    @Test
    fun a_timeout_at_the_shortest_window_still_counts() {
        // The verdict comes one timeout after the send, so the send itself has left the window.
        val timeoutMs = Pacing.TIMEOUT_MS.toLong()
        val stats = stats(timeoutMs + 10 to Outcome.TIMEOUT, 10L to Outcome.PENDING, windowMs = timeoutMs)
        assertEquals(1 to 1, stats.sent to stats.lost)
    }

    @Test
    fun only_the_part_of_the_first_slot_inside_the_window_counts() {
        val stats = stats(5_100L to Outcome.TIMEOUT, 1_000L to reply(1))
        assertEquals(80f, assertNotNull(stats.gonePercent), 0.01f)
    }

    @Test
    fun a_sample_with_no_time_inside_the_window_does_not_count() {
        val stats = stats(6_000L to Outcome.TIMEOUT, 5_000L to reply(1))
        assertEquals(1 to 0, stats.sent to stats.lost)
    }

    @Test
    fun the_time_of_a_pause_belongs_to_nobody() {
        // One second of loss, a pause of 24 seconds, and 20 ms of a reply.
        val stats = stats(
            25_000L to Outcome.TIMEOUT, 24_000L to Outcome.UNOBSERVED, 20L to reply(1), windowMs = 30_000,
        )
        assertEquals(1_000f / 1_020 * 100, assertNotNull(stats.gonePercent), 0.01f)
    }

    @Test
    fun jitter_is_the_average_change_between_neighbours() {
        assertEquals(3.0, stats(300L to reply(10), 200L to reply(14), 100L to reply(12)).jitter)
        // A probe in the air says nothing, so it does not come between two replies.
        assertEquals(4.0, stats(300L to reply(10), 200L to Outcome.PENDING, 100L to reply(14)).jitter)
    }

    @Test
    fun times_keep_their_microseconds() {
        val stats = stats(300L to Outcome.reply(200), 200L to Outcome.reply(400), 100L to Outcome.reply(900))
        assertEquals(0.5, stats.average)
        assertEquals(0.2 to 0.9, stats.best to stats.worst)
    }

    @Test
    fun a_loss_leaves_the_window_step_by_step() {
        val gone = (4_000L..6_000L step 100).map {
            assertNotNull(stats(5_100L to Outcome.TIMEOUT, 1_000L to reply(1), windowMs = it).gonePercent)
        }
        assertTrue(gone.zipWithNext().all { (a, b) -> b in a..a + 5f }, "$gone")
    }

    private fun reply(rttMs: Int) = Outcome.reply(rttMs * 1_000L)

    /** Goes through a real history, as the panel does. */
    private fun stats(vararg samples: Pair<Long, Outcome>, windowMs: Long = 5_000): PanelStats {
        val nowUs = 100_000_000L
        val history = PingHistory()
        samples.forEach { (ageMs, outcome) -> history.append(nowUs - ageMs * 1_000, outcome) }
        val window = SampleWindow().also { history.window(nowUs - windowMs * 1_000, nowUs, it) }
        return panelStats(window, nowUs, windowMs)
    }
}
