package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.ui.theme.PingyColors

/** The controls that lie on the top right of the canvas. The plate stays clear of them. */
private val ControlRowWidth = 192.dp

/** The numbers of the latency lines, and the plate with the reading and the address. */
internal class HudPainter(
    private val measurer: TextMeasurer,
    private val family: FontFamily,
    private val colors: PingyColors,
    private val address: String,
    /** Shrinks the text of the canvas when the font scale of the system is very large. */
    private val textScale: Float,
) {
    private val landmarkStyle = TextStyle(fontSize = (8 * textScale).sp, color = colors.axisText)
    private val landmarks = Array(Landmarks.size) {
        measurer.measure(AnnotatedString(Landmarks[it].toString()), landmarkStyle)
    }

    private var plate: TextLayoutResult? = null
    private var plateText = ""
    private var plateWidth = 0

    fun drawLandmarks(scope: DrawScope, scale: GraphScale) = with(scope) {
        for (index in Landmarks.indices) {
            if (Landmarks[index] > scale.roofMs) continue
            val text = landmarks[index]
            val lineY = size.height - scale.heightOf(Landmarks[index].toFloat())
            drawText(
                textLayoutResult = text,
                topLeft = Offset(
                    x = size.width - text.size.width - 6.dp.toPx(),
                    y = (lineY - text.size.height / 2f).coerceIn(0f, size.height - text.size.height),
                ),
            )
        }
    }

    /** [color] is not part of the layout, so a colour that fades costs no new layout. */
    fun drawPlate(scope: DrawScope, text: String, color: Color) = with(scope) {
        val maxWidth = (size.width - ControlRowWidth.toPx() - 20.dp.toPx()).coerceAtLeast(48.dp.toPx()).toInt()
        val layout = plate?.takeIf { text == plateText && maxWidth == plateWidth }
            ?: measurePlate(text, maxWidth).also {
                plate = it
                plateText = text
                plateWidth = maxWidth
            }
        val left = 10.dp.toPx()
        val top = 6.dp.toPx()
        val padX = 7.dp.toPx()
        val padY = 3.dp.toPx()
        drawRoundRect(
            color = colors.plate,
            topLeft = Offset(left, top),
            size = Size(layout.size.width + padX * 2, layout.size.height + padY * 2),
            cornerRadius = CornerRadius(9.dp.toPx()),
        )
        drawText(
            layout,
            color = color,
            topLeft = Offset(left + padX, top + padY),
            shadow = Shadow(color = color, blurRadius = 14f),
        )
    }

    /** The reading has no colour and no shadow of its own, so both come from the draw call. */
    private fun measurePlate(text: String, maxWidth: Int): TextLayoutResult = measurer.measure(
        text = buildAnnotatedString {
            withStyle(SpanStyle(fontSize = (17 * textScale).sp, fontWeight = FontWeight.Bold)) { append(text) }
            withStyle(
                SpanStyle(color = colors.label, fontSize = (11 * textScale).sp, shadow = Shadow(Color.Transparent)),
            ) { append("   $address") }
        },
        style = TextStyle(fontFamily = family),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        constraints = Constraints(maxWidth = maxWidth),
    )
}
