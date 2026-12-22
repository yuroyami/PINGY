package com.yuroyami.pingy.ui.panel

import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.ui.graph.FrameClock
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals

/** When the big number stops being news. */
@OptIn(ExperimentalCoroutinesApi::class)
class OldReadingTest {

    @Test
    fun a_reply_gets_old_when_the_probes_after_it_wait() = watch {
        probe.reply(nowUs, rttMs = 20.0)
        assertEquals(false, isOldAfter(100))
        probe.history.append(nowUs, Outcome.PENDING)
        assertEquals(false, isOldAfter(900))
        probe.history.append(nowUs, Outcome.PENDING)
        assertEquals(true, isOldAfter(200))
        probe.reply(nowUs, rttMs = 25.0)
        assertEquals(false, isOldAfter(200))
    }

    @Test
    fun a_slow_probe_rate_makes_no_reading_old() = watch {
        probe.reply(nowUs, rttMs = 20.0)
        assertEquals(false, isOldAfter(60_000))
    }

    @Test
    fun a_slow_target_has_more_patience() = watch {
        probe.reply(nowUs, rttMs = 900.0)
        probe.history.append(nowUs, Outcome.PENDING)
        assertEquals(false, isOldAfter(1_700))
        assertEquals(true, isOldAfter(200))
    }

    @Test
    fun a_loss_is_never_old() = watch {
        probe.history.append(nowUs, Outcome.TIMEOUT)
        probe.history.append(nowUs, Outcome.PENDING)
        assertEquals(false, isOldAfter(2_900))
        assertEquals(PingKind.TIMEOUT, state.reading?.kind)
    }

    private class Watched(val still: StillCockpit) {
        val probe = still.probe(FAST_HOST)
        val state = PanelUiState(still.panels[0].session, FrameClock(still.cockpit.clock))
        var nowUs by still::nowUs

        /** The panel reads its number again after 150 ms at most. */
        fun isOldAfter(ms: Long): Boolean? {
            nowUs += ms * 1_000
            still.scheduler.advanceTimeBy(151)
            still.scheduler.runCurrent()
            return state.reading?.isOld
        }
    }

    private fun watch(test: Watched.() -> Unit) = StillCockpit(TwoPanels).use { still ->
        val watched = Watched(still)
        val scope = CoroutineScope(UnconfinedTestDispatcher(still.scheduler) + Job())
        scope.launch { watched.state.watch(reducedMotion = false) { 5_000 } }
        watched.test()
        scope.cancel()
    }
}
