package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.yuroyami.pingy.ui.theme.PingyColors

/** The latencies that get a line and a number, in milliseconds. */
internal val Landmarks = intArrayOf(25, 50, 100, 200, 500)

/** The background, the time grid that moves with the samples, and the latency lines. */
internal class BackdropPainter(private val scale: GraphScale, private val colors: PingyColors) {
    private val sky = Brush.verticalGradient(0f to colors.graphTop, 1f to colors.graphBottom)
    private val vignette = Brush.radialGradient(
        0f to Color.Transparent,
        1f to colors.graphShade,
        center = Offset(scale.widthPx / 2f, scale.heightPx / 2f),
        radius = scale.widthPx * 0.72f,
    )
    private val landmarkY = FloatArray(Landmarks.size) {
        scale.heightPx - scale.heightOf(Landmarks[it].toFloat())
    }

    fun draw(scope: DrawScope, viewUs: Long) = with(scope) {
        drawRect(sky)
        drawRect(vignette)
        drawTimeGrid(viewUs / 1_000)
        for (y in landmarkY) {
            drawLine(colors.graphLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f, alpha = 0.30f)
        }
    }

    /** One line per second, with a faint one at each half second while the window is short. */
    private fun DrawScope.drawTimeGrid(viewMs: Long) {
        val halves = scale.windowMs <= 10_000L
        val step = if (halves) 500L else 1_000L
        var age = viewMs.mod(step)
        var onSecond = !halves || viewMs.mod(1_000L) < 500L
        while (true) {
            val x = size.width - age * scale.pxPerMs
            if (x < 0f) return
            drawLine(
                color = colors.graphLine,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f,
                alpha = if (onSecond) 0.08f else 0.035f,
            )
            age += step
            if (halves) onSecond = !onSecond
        }
    }
}
