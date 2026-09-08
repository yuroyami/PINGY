package com.yuroyami.pingy.ui.main.components

import com.yuroyami.pingy.logic.Ping
import com.yuroyami.pingy.logic.RingBuffer
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * How long one frame's worth of projection takes on a full history.
 *
 * The draw path walks the ring and folds it to pixel columns on every frame,
 * for every visible panel. That work was never measured, so a change that made
 * it quadratic would surface as a stuttering graph on somebody's phone rather
 * than as a failure here.
 *
 * The budget is deliberately loose. This guards against a change in the shape
 * of the work, not against a few percent of drift on a loaded machine.
 */
class ProjectionBudgetTest {

    private val capacity = 6_000
    private val budgetMs = 4.0

    private fun fullRing(): RingBuffer<Ping> {
        val now = TimeSource.Monotonic.markNow()
        val ring = RingBuffer<Ping>(capacity)
        // Newest last, a millisecond apart, with a loss every twentieth so the
        // fold has slot boundaries to deal with.
        for (i in capacity - 1 downTo 0) {
            val at = now - i.milliseconds
            ring.add(if (i % 20 == 0) Ping.timeout(at) else Ping.reply(1.0 + (i % 40), at))
        }
        return ring
    }

    private fun medianOf(samples: List<Double>): Double = samples.sorted()[samples.size / 2]

    @Test
    fun one_frame_of_projection_stays_inside_its_budget() {
        val ring = fullRing()
        val out = ArrayList<Ping>(256)
        val windowMs = 30_000L
        val pxPerMs = 1_000f / windowMs

        fun onePass() {
            val frameNow = TimeSource.Monotonic.markNow()
            gatherVisible(ring, frameNow, 0L, windowMs, out)
            foldColumns(out) { p -> ((frameNow - p.timestamp).inWholeMilliseconds * pxPerMs).toInt() }
        }

        repeat(50) { onePass() }
        val samples = (1..200).map {
            val started = TimeSource.Monotonic.markNow()
            onePass()
            started.elapsedNow().inWholeMicroseconds / 1_000.0
        }

        val median = medianOf(samples)
        println("projection median ${median}ms over a $capacity sample ring, ${out.size} columns")
        assertTrue(
            median < budgetMs,
            "one frame of projection took ${median}ms, over the ${budgetMs}ms budget",
        )
    }

    @Test
    fun a_window_of_statistics_stays_inside_its_budget() {
        val ring = fullRing()
        repeat(20) { computeWindowStats(ring, 30_000) }

        val samples = (1..100).map {
            val started = TimeSource.Monotonic.markNow()
            computeWindowStats(ring, 30_000)
            started.elapsedNow().inWholeMicroseconds / 1_000.0
        }

        val median = medianOf(samples)
        println("statistics median ${median}ms over a $capacity sample ring")
        assertTrue(
            median < budgetMs,
            "one statistics pass took ${median}ms, over the ${budgetMs}ms budget",
        )
    }

    @Test
    fun the_walk_stops_at_the_horizon_rather_than_reading_the_whole_ring() {
        // A short window must cost less than a long one, or the walk is reading
        // history it is never going to draw.
        val ring = fullRing()
        val out = ArrayList<Ping>(256)

        fun medianFor(windowMs: Long): Double {
            repeat(30) { gatherVisible(ring, TimeSource.Monotonic.markNow(), 0L, windowMs, out) }
            return medianOf(
                (1..200).map {
                    val started = TimeSource.Monotonic.markNow()
                    gatherVisible(ring, TimeSource.Monotonic.markNow(), 0L, windowMs, out)
                    started.elapsedNow().inWholeNanoseconds / 1_000.0
                }
            )
        }

        val narrow = medianFor(3_000)
        val wide = medianFor(30_000)
        println("gatherVisible median: 3s window ${narrow}us, 30s window ${wide}us")
        assertTrue(
            narrow < wide,
            "a 3s window (${narrow}us) cost as much as a 30s one (${wide}us); the walk is not stopping early",
        )
    }
}
