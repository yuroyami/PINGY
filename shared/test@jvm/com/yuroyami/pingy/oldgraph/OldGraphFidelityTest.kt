package com.yuroyami.pingy.oldgraph

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.FlakyStore
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.InertEngine
import com.yuroyami.pingy.PingyViewmodel
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.logic.Ping
import com.yuroyami.pingy.ui.adam.LocalViewmodel
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.renderScene
import com.yuroyami.pingy.ui.harness.requireSame
import com.yuroyami.pingy.ui.main.components.PingGraphView
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Proves that [OldGraphCanvas] draws what the graph of the app draws.
 *
 * Delete this test together with `PingGraphView`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OldGraphFidelityTest {

    @AfterTest
    fun restoreDispatcher() = Dispatchers.resetMain()

    @Test
    fun ridge() = check(GraphStyle.MOUNTAIN_SLOPES)

    @Test
    fun bars() = check(GraphStyle.PINGLETTES)

    private fun check(style: GraphStyle) {
        val end = TimeSource.Monotonic.markNow()
        val size = SceneSize(360, 900)

        val scheduler = TestCoroutineScheduler()
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        val vm = PingyViewmodel(FlakyStore(0)) { _, _, _ -> InertEngine() }
        vm.addPanel("1.1.1.1")
        val panel = vm.panels.single()
        panel.styleOverride.value = style
        val ring = OldRing<OldPing>(6_000)
        for (age in 6_000 downTo 100 step 100) {
            val at = end - age.milliseconds
            val rtt = 20.0 + age % 700
            if (age % 1_700 == 0) {
                panel.pings.add(Ping.timeout(at)); ring.add(OldPing(null, OldPingKind.TIMEOUT, at))
            } else {
                panel.pings.add(Ping.reply(rtt, at)); ring.add(OldPing(rtt, OldPingKind.REPLY, at))
            }
        }
        while (!panel.running.value) Thread.sleep(2)

        val app = renderScene(size, lastFrameMs = 960, scheduler = scheduler) {
            CompositionLocalProvider(LocalViewmodel provides vm) {
                PingyTheme(reduceMotion = false) { panel.PingGraphView(now = { end }) }
            }
        }
        // At the same place in the same window, because Skia rounds a curve by its position.
        val reference = renderScene(size, lastFrameMs = 960) {
            PingyTheme(reduceMotion = false) {
                OldGraphCanvas(
                    pings = ring, now = { end }, panelEpoch = end,
                    look = OldLook(style, interFont = PingyTheme.type.family, s = EnStrings),
                    readoutText = "120 ms", readoutColor = oldReadableColor(120),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).height(180.dp),
                )
            }
        }
        vm.removePanel(panel)

        // Inside the border of the panel, and clear of the controls at the top right. The panel
        // around the canvas changes the rounding a little, so a channel may differ by 2 of 255.
        fun compare(part: String, left: Int, top: Int, right: Int, bottom: Int) {
            val name = "fidelity-$style-$part"
            val result = requireSame(
                name, reference.crop(left, top, right, bottom), app.crop(left, top, right, bottom), tolerance = 2,
            )
            println("$name: $result")
        }
        compare("left", 56, 48, 304, 356)
        compare("right", 304, 128, 664, 356)
    }
}
