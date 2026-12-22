package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.ui.theme.PingyColors

private val StripHeight = 4.dp

/** One lost probe in a long window is still this wide. */
private val NarrowestStrip = 2.dp

/** A red strip at the bottom of the graph for every probe that got no answer. */
internal class LossPainter(private val colors: PingyColors) {
    fun draw(scope: DrawScope, frame: GraphFrame) = with(scope) {
        val height = StripHeight.toPx()
        for (slot in 0 until frame.count) {
            if (!frame.lost[slot] || frame.endX[slot] <= 0f) continue
            val left = frame.startX[slot].coerceAtLeast(0f)
            drawRect(
                color = colors.fault,
                topLeft = Offset(left, size.height - height),
                size = Size((frame.endX[slot] - left).coerceAtLeast(NarrowestStrip.toPx()), height),
                alpha = 0.9f,
            )
        }
    }
}
