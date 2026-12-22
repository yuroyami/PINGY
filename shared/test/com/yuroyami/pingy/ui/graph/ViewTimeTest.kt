package com.yuroyami.pingy.ui.graph

import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.SampleWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which moment is at the right edge of a graph, and which samples belong to it. */
class ViewTimeTest {

    private var nowUs = 100_000_000L
    private val history = PingHistory()
    private val clock = FrameClock(CoreClock { nowUs })
    private val view = ViewTime(history, clock).apply { onScreen = true }

    @Test
    fun a_live_graph_shows_the_moment_of_the_newest_frame() {
        assertEquals(nowUs, view.viewUs)
        pass(ms = 500)
        assertEquals(nowUs, view.viewUs)
    }

    @Test
    fun a_resting_graph_stays_at_its_moment() {
        view.restAt(99_000_000)
        pass(ms = 10_000)
        assertEquals(99_000_000, view.viewUs)
    }

    @Test
    fun it_follows_the_present_again_without_a_glide() {
        view.restAt(99_000_000)
        pass(ms = 10_000)
        view.followPresent()
        assertEquals(nowUs, view.viewUs)
    }

    @Test
    fun a_held_graph_keeps_its_moment_and_its_samples() {
        reply(rttMs = 10)
        val waiting = history.append(nowUs, Outcome.PENDING)
        val heldAtUs = nowUs
        view.hold(x = 40f)

        history.settle(waiting, Outcome.reply(20_000))
        pass(ms = 5_000)
        reply(rttMs = 30)

        assertEquals(heldAtUs, view.viewUs)
        assertEquals(listOf(PingKind.REPLY, PingKind.PENDING), kinds(0, nowUs))
        view.release()
        assertEquals(listOf(PingKind.REPLY, PingKind.REPLY, PingKind.REPLY), kinds(0, nowUs))
    }

    @Test
    fun the_copy_of_a_held_graph_gives_the_same_samples_as_the_history() {
        repeat(50) {
            pass(ms = 100)
            reply(rttMs = it)
        }
        val fromUs = listOf(0L, nowUs - 4_000_000, nowUs - 2_050_000, nowUs - 1, nowUs, nowUs + 1)
        val before = fromUs.map { moments(it, nowUs) }
        view.hold(x = 0f)
        assertEquals(before, fromUs.map { moments(it, nowUs) })
    }

    @Test
    fun a_released_graph_glides_back_and_never_goes_back_in_time() {
        view.hold(x = 40f)
        val heldAtUs = view.viewUs
        pass(ms = 3_000)
        view.release()
        assertEquals(heldAtUs, view.viewUs, "the glide starts where the finger left the graph")

        var last = view.viewUs
        repeat(35) {
            pass(ms = 10)
            assertTrue(view.viewUs in last..nowUs, "the view jumped")
            last = view.viewUs
        }
        assertEquals(nowUs, last, "the glide ends at the present")
        pass(ms = 10)
        assertEquals(nowUs, view.viewUs)
    }

    @Test
    fun a_finger_can_stop_the_glide() {
        view.hold(x = 40f)
        pass(ms = 3_000)
        view.release()
        pass(ms = 100)
        val onTheWayUs = view.viewUs
        view.hold(x = 50f)
        pass(ms = 1_000)
        assertEquals(onTheWayUs, view.viewUs)
        view.release()
        assertEquals(onTheWayUs, view.viewUs)
    }

    @Test
    fun a_held_graph_that_was_paused_goes_to_the_pause_on_release() {
        view.hold(x = 40f)
        val heldAtUs = view.viewUs
        pass(ms = 2_000)
        view.restAt(nowUs)
        assertEquals(heldAtUs, view.viewUs)
        view.release()
        pass(ms = 2_000)
        assertEquals(heldAtUs + 2_000_000, view.viewUs)
    }

    @Test
    fun the_cursor_exists_only_while_a_finger_holds_the_graph() {
        view.moveCursor(10f)
        assertTrue(view.cursorX.isNaN())
        view.hold(x = 40f)
        view.moveCursor(60f)
        assertEquals(60f, view.cursorX)
        view.release()
        assertTrue(view.cursorX.isNaN())
    }

    private fun pass(ms: Long) {
        nowUs += ms * 1_000
        clock.refresh()
    }

    private fun reply(rttMs: Int) {
        history.append(nowUs, Outcome.reply(rttMs * 1_000L))
    }

    private fun window(fromUs: Long, toUs: Long) = SampleWindow().also { view.window(fromUs, toUs, it) }

    private fun kinds(fromUs: Long, toUs: Long) = window(fromUs, toUs).let { w -> List(w.size) { w.outcome(it).kind } }

    private fun moments(fromUs: Long, toUs: Long) =
        window(fromUs, toUs).let { w -> List(w.size) { Triple(w.index(it), w.sentAtUs(it), w.outcome(it)) } }
}
