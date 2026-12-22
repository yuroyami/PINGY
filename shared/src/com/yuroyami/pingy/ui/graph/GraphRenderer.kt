package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.probe.SampleWindow
import com.yuroyami.pingy.ui.theme.PingyColors

/** A very fast reply still shows a bar of this height. */
private val MinBarHeight = 2.5.dp

/** The light top of the ridge. */
private val RidgeCrest = 2.dp

/** Draws one graph. It keeps its buffers and its fading effects from frame to frame. */
internal class GraphRenderer(
    table: PingColorTable,
    private val colors: PingyColors,
    private val rules: GraphRules,
) {
    private val samples = SampleWindow()
    private val frame = GraphFrame()
    private val projector = GraphProjector(table, rules)
    private val bars = BarsPainter()
    private val ridge = RidgePainter()
    private val losses = LossPainter(colors)
    private val edge = EdgePainter(colors)

    // These follow the canvas size and the config, and stay the same from frame to frame.
    private var size = Size.Zero
    private var config: GraphConfig? = null
    private lateinit var scale: GraphScale
    private lateinit var backdrop: BackdropPainter

    fun draw(
        scope: DrawScope,
        config: GraphConfig,
        source: SampleSource,
        time: GraphTime,
        readout: GraphReadout,
        hud: HudPainter,
        scrub: ScrubPainter,
        animated: Boolean,
    ) {
        if (scope.size.minDimension < 1f) return
        if (scope.size != size || config != this.config) {
            size = scope.size
            this.config = config
            scale = GraphScale(config, size.width, size.height)
            backdrop = BackdropPainter(scale, colors)
        }

        val frameMs = time.frameMs
        val viewUs = time.viewUs
        val cursorX = time.cursorX
        val held = !cursorX.isNaN()
        // One more millisecond, because the age of a sample is cut to whole milliseconds.
        source.window(viewUs - (scale.windowMs + 1) * 1_000, viewUs, samples)
        projector.project(
            samples, viewUs, scale,
            minHeightPx = with(scope) { MinBarHeight.toPx() },
            births = animated && !held,
            out = frame,
        )

        backdrop.draw(scope, viewUs)
        scope.drawIntoCanvas { canvas ->
            when (scale.style) {
                GraphStyle.PINGLETTES -> bars.draw(canvas, frame, scale)
                GraphStyle.MOUNTAIN_SLOPES -> ridge.draw(canvas, frame, scale, with(scope) { RidgeCrest.toPx() })
            }
        }
        losses.draw(scope, frame)
        edge.draw(scope, frame, frameMs, held, animated)
        hud.drawLandmarks(scope, scale)
        readout.text?.let { hud.drawPlate(scope, it, readout.color) }
        if (held) {
            val slot = if (rules.containmentPick) frame.pick(cursorX)
                       else frame.pickNearest(((size.width - cursorX) / scale.pxPerMs).toLong())
            scrub.draw(scope, frame, samples, slot, cursorX)
        }
    }
}
