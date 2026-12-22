package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.ui.theme.PingyColors
import kotlin.math.exp

/** How much of the canvas height the peak line falls in one second. */
private const val PEAK_FALL_PER_SEC = 0.22f

/** How fast the glow follows the colour of the newest bar. */
private const val GLOW_CHASE_PER_SEC = 10f
private const val GLOW_ALPHA = 0.13f
private val GlowWidth = 28.dp

/** The glow at the right edge and the dashed peak line. Both remember the frame before. */
internal class EdgePainter(private val colors: PingyColors) {
    private val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
    private var lastFrameMs = 0L
    private var glow = Color.Unspecified
    private var peak = 0f

    // The last brush, for frames where the glow has the same colour.
    private var brush: Brush? = null
    private var brushColor = Color.Unspecified
    private var brushEnd = 0f

    fun draw(scope: DrawScope, frame: GraphFrame, frameMs: Long, held: Boolean, animated: Boolean) {
        val seconds = (frameMs - lastFrameMs).coerceIn(0L, 100L) / 1_000f
        lastFrameMs = frameMs
        if (!held) {
            if (frame.newest >= 0) scope.drawGlow(frame, seconds, animated)
            peak = if (animated) maxOf(frame.peak, peak - PEAK_FALL_PER_SEC * seconds) else frame.peak
        }
        if (peak > 0.02f) scope.drawPeak()
    }

    private fun DrawScope.drawGlow(frame: GraphFrame, seconds: Float, animated: Boolean) {
        val target = Color(frame.argb[frame.newest])
        val chase = if (animated) 1f - exp(-seconds * GLOW_CHASE_PER_SEC) else 1f
        glow = if (glow == Color.Unspecified) target else lerp(glow, target, chase)
        val edgeColor = glow.copy(alpha = GLOW_ALPHA * frame.presence[frame.newest])
        val width = GlowWidth.toPx()
        val fill = brush.takeIf { edgeColor == brushColor && brushEnd == size.width }
            ?: Brush.horizontalGradient(
                0f to Color.Transparent,
                1f to edgeColor,
                startX = size.width - width,
                endX = size.width,
            ).also {
                brush = it
                brushColor = edgeColor
                brushEnd = size.width
            }
        drawRect(fill, topLeft = Offset(size.width - width, 0f), size = Size(width, size.height))
    }

    private fun DrawScope.drawPeak() {
        val y = size.height - peak * size.height
        drawLine(
            color = colors.peakLine,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 2f,
            pathEffect = dash,
            alpha = 0.75f * ((peak - 0.02f) / 0.05f).coerceIn(0f, 1f),
        )
    }
}
