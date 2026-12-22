package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PingHistoryTest {
    private val history = PingHistory()
    private val window = SampleWindow()

    private fun SampleWindow.moments() = List(size) { sentAtUs(it) }

    @Test
    fun an_outcome_keeps_its_detail() {
        val reply = Outcome.reply(1_234)
        assertEquals(PingKind.REPLY, reply.kind)
        assertEquals(1_234, reply.rttUs)
        assertNull(reply.fault)

        for (fault in LocalFault.entries) for (errno in listOf(0, 65, 0xFFFFF)) {
            val outcome = Outcome.fault(fault, errno)
            assertEquals(PingKind.LOCAL_FAULT, outcome.kind)
            assertEquals(fault, outcome.fault)
            assertEquals(errno, outcome.errno)
        }
        assertEquals(PingKind.TIMEOUT, Outcome.UNREACHABLE.kind, "unreachable is a loss like silence")
        assertTrue(Outcome.UNREACHABLE.isUnreachable)
        assertFalse(Outcome.TIMEOUT.isUnreachable)
        assertEquals(268_435_455, Outcome.reply(Long.MAX_VALUE).rttUs, "a huge value does not spill into the kind")
        assertEquals(0, Outcome.reply(-5).rttUs)
    }

    @Test
    fun an_empty_history_gives_an_empty_window() {
        history.window(0, Long.MAX_VALUE, window)
        assertEquals(0, window.size)
        history.newest(10, window)
        assertEquals(0, window.size)
    }

    @Test
    fun an_outcome_lands_in_the_slot_of_its_probe() {
        val first = history.append(100, Outcome.PENDING)
        val second = history.append(200, Outcome.PENDING)
        assertTrue(history.settle(second, Outcome.reply(50)))
        assertTrue(history.settle(first, Outcome.TIMEOUT))
        assertFalse(history.settle(first, Outcome.reply(1)), "the first outcome is final")
        assertFalse(history.settle(second + 1, Outcome.TIMEOUT), "nothing is there yet")
        assertEquals(listOf(PingKind.TIMEOUT, PingKind.REPLY), history.samples().map { it.kind })
    }

    @Test
    fun a_window_starts_one_sample_early() {
        for (at in listOf(100L, 200L, 300L, 400L, 500L)) history.append(at, Outcome.TIMEOUT)
        history.window(250, 400, window)
        assertEquals(listOf(200L, 300L, 400L), window.moments())
        assertEquals(1L, window.index(0))
        history.window(0, 1_000, window)
        assertEquals(5, window.size)
        history.window(600, 700, window)
        assertEquals(listOf(500L), window.moments(), "the newest sample still owns this time")
        history.window(0, 50, window)
        assertEquals(0, window.size)
    }

    @Test
    fun the_newest_samples_come_oldest_first() {
        for (at in 1L..10) history.append(at, Outcome.TIMEOUT)
        history.newest(3, window)
        assertEquals(listOf(8L, 9L, 10L), window.moments())
        history.newest(0, window)
        assertEquals(0, window.size)
    }

    @Test
    fun a_full_ring_keeps_the_newest_samples() {
        val total = PingHistory.CAPACITY * 2L + 100
        for (at in 0 until total) history.append(at, Outcome.reply(at % 1_000))
        history.newest(PingHistory.CAPACITY * 4, window)
        assertEquals(PingHistory.CAPACITY - PingHistory.GUARD, window.size)
        for (i in 0 until window.size) {
            assertEquals(total - window.size + i, window.sentAtUs(i))
            assertEquals(((total - window.size + i) % 1_000).toInt(), window.outcome(i).rttUs)
        }
        assertFalse(history.settle(total - PingHistory.CAPACITY - 1, Outcome.TIMEOUT), "that slot belongs to a newer probe")
    }

    @Test
    fun a_late_outcome_never_lands_in_a_reused_slot() {
        val old = history.append(1, Outcome.PENDING)
        for (at in 2L..PingHistory.CAPACITY + 1L) history.append(at, Outcome.PENDING)
        assertFalse(history.settle(old, Outcome.TIMEOUT))
        assertEquals(0, history.samples().count(PingKind.TIMEOUT))
    }

    @Test
    fun a_reader_drops_what_the_writer_reused_during_the_copy() {
        for (at in 0L until PingHistory.CAPACITY) history.append(at, Outcome.TIMEOUT)
        val end = history.end
        history.copy(first = PingHistory.GUARD.toLong(), last = end, out = window)
        repeat(1_000) { history.append(end + it, Outcome.TIMEOUT) }
        history.dropReused(window)
        assertEquals(1_000L + PingHistory.GUARD, window.index(0))
        assertEquals(1_000L + PingHistory.GUARD, window.sentAtUs(0))
        assertEquals(end - 1, window.sentAtUs(window.size - 1))

        repeat(PingHistory.CAPACITY) { history.append(end + 1_000 + it, Outcome.TIMEOUT) }
        history.dropReused(window)
        assertEquals(0, window.size, "the writer went all the way around")
    }

    @Test
    fun samples_never_go_back_in_time() {
        history.append(500, Outcome.PENDING)
        history.append(400, Outcome.UNOBSERVED)
        assertEquals(listOf(500L, 500L), history.samples().map { it.sentAtUs })
    }

    @Test
    fun every_write_changes_the_revision() {
        val seen = mutableSetOf(history.revision)
        val index = history.append(1, Outcome.PENDING)
        assertTrue(seen.add(history.revision))
        history.settle(index, Outcome.TIMEOUT)
        assertTrue(seen.add(history.revision))
        history.settle(index, Outcome.TIMEOUT)
        assertFalse(seen.add(history.revision), "nothing was written")
    }
}
