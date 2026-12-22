package com.yuroyami.pingy.probe

import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PingHistoryRaceTest {

    /** The writer goes around the ring as fast as it can while a reader copies all of it. */
    @Test
    fun a_reader_never_sees_a_torn_or_reused_slot() {
        val history = PingHistory()
        val total = 40_000_000L
        val writer = thread {
            // The outcome follows from the moment, and the moment from the index, so any mix is visible.
            for (i in 0 until total) history.append(i * 3, Outcome.reply(i % 100_000_000))
        }
        val window = SampleWindow()
        var reads = 0
        var samples = 0L
        var bad = 0
        while (writer.isAlive) {
            history.newest(PingHistory.CAPACITY, window)
            for (i in 0 until window.size) {
                val index = window.index(i)
                if (window.sentAtUs(i) != index * 3 || window.outcome(i).rttUs.toLong() != index % 100_000_000) bad++
            }
            reads++
            samples += window.size
        }
        writer.join()
        assertEquals(0, bad, "of $samples samples in $reads reads")
        assertTrue(samples > 0, "the reader did overlap with the writer")
    }
}
