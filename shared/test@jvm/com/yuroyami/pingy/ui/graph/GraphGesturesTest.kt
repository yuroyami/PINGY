package com.yuroyami.pingy.ui.graph

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.SceneSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a finger on a graph does. The graph is in a list, as in the app. */
class GraphGesturesTest {

    private val view = ViewTime(PingHistory(), FrameClock(CoreClock { 1_000_000 }))
    private var taps = 0
    private lateinit var list: ScrollState

    @Test
    fun a_tap_is_a_tap() = withGraph { run ->
        run.touch(PointerEventType.Press, 100f, 100f)
        run.play(64)
        run.touch(PointerEventType.Release, 100f, 100f)
        run.play(32)
        assertEquals(1, taps)
    }

    @Test
    fun a_finger_that_rests_holds_the_graph_and_then_moves_over_it() = withGraph { run ->
        run.touch(PointerEventType.Press, 100f, 100f)
        run.play(320)
        assertTrue(view.cursorX.isNaN(), "too early for a long press")
        run.play(480)
        assertEquals(100f, view.cursorX)
        // Up and down does not scroll the list any more.
        for (step in 1..5) {
            run.touch(PointerEventType.Move, 100f + 4 * step, 100f - 10 * step)
            run.play(16)
        }
        assertEquals(120f, view.cursorX)
        run.touch(PointerEventType.Release, 120f, 50f)
        run.play(32)
        assertTrue(view.cursorX.isNaN())
        assertEquals(0, taps)
        assertEquals(0, list.value)
    }

    @Test
    fun a_sideways_drag_holds_the_graph_until_the_finger_is_gone() = withGraph { run ->
        run.touch(PointerEventType.Press, 100f, 100f)
        for (x in 110..200 step 10) {
            run.play(16)
            run.touch(PointerEventType.Move, x.toFloat(), 100f)
        }
        run.play(800)
        assertEquals(200f, view.cursorX)
        run.touch(PointerEventType.Release, 200f, 100f)
        run.play(32)
        assertTrue(view.cursorX.isNaN())
        assertEquals(0, taps)
        assertEquals(0, list.value)
    }

    @Test
    fun a_drag_up_scrolls_the_list_and_leaves_the_graph_alone() = withGraph { run ->
        run.touch(PointerEventType.Press, 100f, 150f)
        for (y in 140 downTo 40 step 10) {
            run.play(16)
            run.touch(PointerEventType.Move, 100f, y.toFloat())
        }
        run.play(16)
        assertTrue(view.cursorX.isNaN())
        run.touch(PointerEventType.Release, 100f, 40f)
        run.play(32)
        assertTrue(list.value > 0, "the list did not scroll")
        assertEquals(0, taps)
    }

    private fun withGraph(test: (SceneRun) -> Unit) = SceneRun(SceneSize(300, 300, density = 1f)) {
        list = rememberScrollState()
        Column(Modifier.verticalScroll(list)) {
            Box(
                Modifier.fillMaxWidth().height(200.dp)
                    .graphGestures(view, onTap = { taps++ }),
            )
            Spacer(Modifier.height(1_000.dp))
        }
    }.use { run ->
        run.frame()
        test(run)
    }
}
