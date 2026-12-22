package com.yuroyami.pingy.ui.graph

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.Color
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.oldgraph.OldGraphCanvas
import com.yuroyami.pingy.oldgraph.OldLook
import com.yuroyami.pingy.oldgraph.OldScrub
import com.yuroyami.pingy.oldgraph.oldReadableColor
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.renderFrames
import com.yuroyami.pingy.ui.harness.requireSame
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds

/**
 * Draws the same samples with the reference renderer and with [GraphCanvas], and compares the pixels.
 *
 * Bars must match exactly. The ridge mixes its colours with other rounding, so there a channel may
 * differ by 2 of 255.
 */
class GraphPixelsTest {

    /** Phone, small tablet and wide window. The canvas height of the app follows the window. */
    private val sizes = listOf(
        SceneSize(336, 160, density = 1f),
        SceneSize(336, 160, density = 3f),
        SceneSize(640, 200, density = 1f),
        SceneSize(640, 200, density = 3f),
        SceneSize(1_200, 180, density = 1f),
        SceneSize(1_200, 180, density = 3f),
    )

    /** The picture is compared at the start, inside the spring of a new bar, and after it. */
    private val frames = listOf(0L, 96L, 304L)

    @Test
    fun live() = compareAll("live", TestHistory.mixed(seed = 1, everyMs = 90))

    @Test
    fun one_probe_per_second() = compareAll("sparse", TestHistory.mixed(seed = 2, everyMs = 1_000))

    @Test
    fun hundred_probes_per_second() = compareAll("dense", TestHistory.mixed(seed = 3, everyMs = 10))

    @Test
    fun a_fast_local_target() = compareAll("local", TestHistory.mixed(seed = 4, everyMs = 60, typicalMs = 0.6))

    @Test
    fun no_samples() = compareAll("empty", TestHistory.empty())

    @Test
    fun every_probe_lost() = compareAll("lost", TestHistory.allLost())

    @Test
    fun paused() = compareAll("paused", TestHistory.mixed(seed = 5, everyMs = 90), Case(paused = true))

    @Test
    fun held_by_a_finger() {
        val history = TestHistory.mixed(seed = 6, everyMs = 90)
        for (share in listOf(0f, 0.13f, 0.5f, 0.77f, 1f)) {
            compareAll("held-$share", history, Case(cursorShare = share), sizes.take(2) + sizes.last())
        }
    }

    @Test
    fun gliding_back_after_a_hold() =
        compareAll("glide", TestHistory.mixed(seed = 7, everyMs = 90), Case(glideMs = 1_000), sizes.take(2))

    @Test
    fun large_text() {
        val history = TestHistory.mixed(seed = 8, everyMs = 90)
        for (fontScale in listOf(1.35f, 2f)) {
            compareAll("text-$fontScale", history, only = sizes.take(3).map { it.copy(fontScale = fontScale) })
            compareAll(
                "text-held-$fontScale", history, Case(cursorShare = 0.4f),
                sizes.take(2).map { it.copy(fontScale = fontScale) },
            )
        }
    }

    @Test
    fun other_settings() {
        val history = TestHistory.mixed(seed = 9, everyMs = 120, fromMs = 40_000)
        compareAll("low-roof", history, Case(roofMs = 100, curve = 0f), sizes.take(2))
        compareAll("high-roof", history, Case(roofMs = 3_000, curve = 40f, timeframeMs = 3_000), sizes.take(2))
        compareAll("long-window", history, Case(timeframeMs = 30_000), sizes.take(2))
        compareAll("reduced-motion", history, Case(animated = false), sizes.take(2))
    }

    // ---- fixture

    private class Case(
        val paused: Boolean = false,
        val cursorShare: Float? = null,
        val glideMs: Long = 0,
        val roofMs: Int = 1_000,
        val curve: Float = 15f,
        val timeframeMs: Long = 5_000,
        val animated: Boolean = true,
    )

    private fun compareAll(name: String, history: TestHistory, case: Case = Case(), only: List<SceneSize> = sizes) {
        for (size in only) for (style in GraphStyle.entries) {
            val old = drawOld(history, case, style, size)
            val new = drawNew(history, case, style, size)
            for (index in frames.indices) {
                val label = "$name-$style-${size.widthDp}x${size.density}-${frames[index]}ms"
                val tolerance = if (style == GraphStyle.PINGLETTES) 0 else 2
                val result = requireSame(label, old[index], new[index], tolerance)
                println("$label: $result")
            }
        }
    }

    /** A colour that is different on every frame, as it is while the reading fades to a new one. */
    private fun readoutColorAt(ms: Long): Color = oldReadableColor((ms * 7 % 1_500).toInt())

    private fun drawOld(history: TestHistory, case: Case, style: GraphStyle, size: SceneSize) = run {
        // While held, the clock runs on for two seconds, and the graph must stay at the frozen moment.
        val aheadMs = if (case.cursorShare != null) 2_000L else 0L
        val frameTime = FrameTime()
        renderFrames(size, frames) {
            frameTime.Run()
            PingyTheme(reduceMotion = false) {
                val at = frameTime.ms
                val moved = if (case.paused || case.cursorShare != null) 0L else at
                OldGraphCanvas(
                    pings = history.old,
                    now = { history.endMark + (moved + aheadMs).milliseconds },
                    panelEpoch = history.endMark + (case.glideMs % 1_000).milliseconds,
                    look = OldLook(
                        style, case.roofMs, case.curve, case.timeframeMs, "connectivitycheck.gstatic.com",
                        PingyTheme.type.family, EnStrings, case.animated,
                    ),
                    readoutText = if (case.paused) EnStrings.paused else "124 ms",
                    readoutColor = readoutColorAt(at),
                    scrub = case.cursorShare?.let { OldScrub(history.endMark, it * size.widthPx) },
                    glideOffsetMs = case.glideMs,
                )
            }
        }
    }

    private fun drawNew(history: TestHistory, case: Case, style: GraphStyle, size: SceneSize) = run {
        val frameTime = FrameTime()
        val time = object : GraphTime {
            override val frameMs get() = frameTime.ms
            override val viewUs: Long
                get() {
                    val moved = if (case.paused || case.cursorShare != null) 0L else frameTime.ms
                    return history.endUs + (moved - case.glideMs) * 1_000
                }
            override val cursorX get() = case.cursorShare?.let { it * size.widthPx } ?: Float.NaN
        }
        val readout = object : GraphReadout {
            override val text = if (case.paused) EnStrings.paused else "124 ms"
            override val color get() = readoutColorAt(frameTime.ms)
        }
        renderFrames(size, frames) {
            frameTime.Run()
            PingyTheme(reduceMotion = false) {
                GraphCanvas(
                    source = history.new::window,
                    config = GraphConfig(style, case.roofMs, case.curve, case.timeframeMs),
                    time = time,
                    readout = readout,
                    address = "connectivitycheck.gstatic.com",
                    rules = GraphRules(containmentPick = false),
                    animated = case.animated,
                )
            }
        }
    }

    private class FrameTime {
        var ms by mutableLongStateOf(0L)
            private set

        @Composable
        fun Run() = LaunchedEffect(Unit) { while (true) withFrameMillis { ms = it } }
    }
}
