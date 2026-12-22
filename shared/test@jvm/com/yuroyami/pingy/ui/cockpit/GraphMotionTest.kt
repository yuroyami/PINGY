package com.yuroyami.pingy.ui.cockpit

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.PixelImage
import com.yuroyami.pingy.ui.harness.SLOW_HOST
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.diff
import com.yuroyami.pingy.ui.harness.graphOf
import com.yuroyami.pingy.ui.harness.live
import com.yuroyami.pingy.ui.harness.requireSame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** When a graph moves, and when it must not. */
class GraphMotionTest {

    // ---- pictures

    @Test
    fun a_paused_graph_does_not_move_when_it_is_drawn_again() = withTwoPanels { run ->
        live(run, 480)
        panels.forEach { cockpit.setPaused(it.settings.host, true) }
        val paused = live(run, 960)

        nowUs += 10_000_000
        // Another style and back draws every canvas again.
        cockpit.edit(FAST_HOST) { it.copy(style = GraphStyle.PINGLETTES) }
        assertTrue(diff(paused, live(run, 32)).changed > 0, "the graph was not drawn again")
        cockpit.edit(FAST_HOST) { it.copy(style = null) }
        requireSame("paused", paused, live(run, 32))
    }

    @Test
    fun a_held_graph_does_not_move_while_samples_arrive() = withTwoPanels { run ->
        live(run, 480)
        val graph = run.scene.graphOf(FAST_HOST).boundsInRoot
        drag(run, graph, byPx = 80f)
        val held = live(run, 800).part(graph)

        probe(FAST_HOST).history.apply { settle(end - 1, Outcome.reply(900_000)) }
        var frames = 0
        live(run, 1_600) {
            if (++frames % 5 == 0) probe(FAST_HOST).reply(nowUs, rttMs = 20.0 + frames)
        }
        // The finger goes away and comes back, so the canvas is drawn again.
        run.touch(PointerEventType.Move, graph.center.x + 40f, graph.center.y)
        assertTrue(diff(held, live(run, 16).part(graph)).changed > 0, "the graph was not drawn again")
        run.touch(PointerEventType.Move, graph.center.x + 80f, graph.center.y)
        requireSame("held", held, live(run, 16).part(graph))

        run.touch(PointerEventType.Release, graph.center.x + 80f, graph.center.y)
        assertTrue(diff(held, live(run, 480).part(graph)).changed > 0, "the released graph did not move on")
    }

    @Test
    fun the_statistics_of_a_held_graph_stay_too() = withTwoPanels { run ->
        live(run, 480)
        val graph = run.scene.graphOf(FAST_HOST).boundsInRoot
        val deck = Rect(graph.left, graph.bottom, graph.right, graph.bottom + 60f)
        drag(run, graph, byPx = 80f)
        val held = live(run, 800).part(deck)
        val later = live(run, 1_600) { probe(FAST_HOST).reply(nowUs, rttMs = 700.0) }
        requireSame("held-statistics", held, later.part(deck))
    }

    // ---- frames

    @Test
    fun a_live_cockpit_asks_for_every_frame() = withTwoPanels { run ->
        assertEquals(60, framesAskedFor(run))
    }

    @Test
    fun a_paused_cockpit_asks_for_no_frame() = withTwoPanels { run ->
        live(run, 480)
        panels.forEach { cockpit.setPaused(it.settings.host, true) }
        assertEquals(0, framesAskedFor(run))
    }

    @Test
    fun one_live_panel_keeps_the_frames_coming_and_its_pause_stops_them() = withTwoPanels { run ->
        cockpit.setPaused(FAST_HOST, true)
        assertEquals(60, framesAskedFor(run))
        cockpit.setPaused(SLOW_HOST, true)
        assertEquals(0, framesAskedFor(run))
        cockpit.setPaused(FAST_HOST, false)
        assertEquals(60, framesAskedFor(run))
    }

    @Test
    fun a_held_graph_asks_for_no_frame() = withTwoPanels { run ->
        cockpit.setPaused(SLOW_HOST, true)
        live(run, 480)
        drag(run, run.scene.graphOf(FAST_HOST).boundsInRoot, byPx = 80f)
        assertEquals(0, framesAskedFor(run) { probe(FAST_HOST).reply(nowUs, rttMs = 30.0) })
    }

    @Test
    fun reduced_motion_asks_for_a_frame_only_when_there_is_a_new_sample() =
        withTwoPanels(TwoPanels.copy(reduceMotion = true)) { run ->
            panels.forEach { it.session.toggleDeck() }
            assertEquals(0, framesAskedFor(run))
            // One sample moves the graph once and changes the reading once.
            probe(FAST_HOST).reply(nowUs, rttMs = 300.0)
            assertTrue(framesAskedFor(run, settleMs = 0) in 1..4)
            assertEquals(0, framesAskedFor(run))
        }

    @Test
    fun a_panel_that_scrolls_out_of_sight_asks_for_no_frame() = StillCockpit(TwoPanels).use { still ->
        still.fillTwo()
        still.panels.forEach { it.session.toggleDeck() }
        var above by mutableStateOf(0.dp)
        still.open { cockpit ->
            val panels by cockpit.panels.collectAsState()
            val states = remember { PanelStates(cockpit.clock) }
            LaunchedEffect(states) { states.clock.run() }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(above))
                panels.forEach {
                    val actions = CockpitPanelActions(cockpit, it.session)
                    CockpitPanel(it, GraphStyle.PINGLETTES, states.of(it.session), actions)
                }
            }
        }.use { run ->
            assertEquals(60, still.framesAskedFor(run))
            above = 2_000.dp
            assertEquals(0, still.framesAskedFor(run))
            above = 0.dp
            assertEquals(60, still.framesAskedFor(run))
        }
    }

    @Test
    fun an_open_list_of_samples_asks_for_a_frame_each_second_and_not_more() = withTwoPanels { run ->
        panels.forEach { cockpit.setPaused(it.settings.host, true) }
        panels[0].session.switchDeck(Deck.SAMPLES)
        assertTrue(framesAskedFor(run) <= 2)
    }

    // ---- fixture

    private fun withTwoPanels(settings: CockpitSettings = TwoPanels, test: StillCockpit.(SceneRun) -> Unit) =
        StillCockpit(settings).use { still ->
            still.fillTwo()
            still.open().use { run ->
                still.live(run, 16)
                still.test(run)
            }
        }

    /** Lets every animation end, then counts how many of the next 60 frames the screen asked for. */
    private fun StillCockpit.framesAskedFor(
        run: SceneRun,
        settleMs: Long = 1_600,
        onFrame: () -> Unit = {},
    ): Int {
        if (settleMs > 0) live(run, settleMs, onFrame)
        var asked = 0
        repeat(60) {
            nowUs += run.frameMs * 1_000
            onFrame()
            if (run.wantsFrame()) asked++
            run.frame()
        }
        return asked
    }

    /** A finger goes down in the middle of [graph] and moves sideways. It stays down. */
    private fun StillCockpit.drag(run: SceneRun, graph: Rect, byPx: Float) {
        run.touch(PointerEventType.Press, graph.center.x, graph.center.y)
        for (step in 1..4) {
            live(run, 16)
            run.touch(PointerEventType.Move, graph.center.x + byPx * step / 4, graph.center.y)
        }
    }

    private fun PixelImage.part(area: Rect) =
        crop(area.left.toInt(), area.top.toInt(), area.right.toInt(), area.bottom.toInt())
}
