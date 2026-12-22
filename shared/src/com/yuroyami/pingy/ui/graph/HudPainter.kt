package com.yuroyami.pingy.ui.graph

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.ui.theme.PingyColors
import com.yuroyami.pingy.ui.theme.PingyDimens

/** A long address gets smaller text until all of it fits. Its end can be what tells two hosts apart. */
private const val ADDRESS_SP = 11f
private const val SMALLEST_ADDRESS_SP = 1f

private val PlateLeft = 10.dp
private val PlatePadX = 7.dp
private val PlatePadY = 3.dp

/** Space between the plate and the buttons. */
private val PlateGap = 4.dp

/** The width for the address on a canvas of [canvasWidth] pixels. */
internal fun Density.addressRoom(canvasWidth: Float): Int {
    val taken = PlateLeft + PlatePadX * 2 + PlateGap + PingyDimens.controlsWidth
    return (canvasWidth - taken.toPx()).coerceAtLeast(48.dp.toPx()).toInt()
}

/** The numbers of the latency lines, and the plate with the reading above the address. */
internal class HudPainter(
    private val measurer: TextMeasurer,
    family: FontFamily,
    private val colors: PingyColors,
    private val address: String,
    /** Shrinks the text of the canvas when the font scale of the system is very large. */
    private val textScale: Float,
) {
    private val landmarkStyle = TextStyle(fontSize = (8 * textScale).sp, color = colors.axisText)
    private val landmarks = Array(Landmarks.size) {
        measurer.measure(AnnotatedString(Landmarks[it].toString()), landmarkStyle)
    }

    /** Digits of one width, so the number does not shake while it changes. */
    private val readingStyle = TextStyle(
        fontFamily = family,
        fontSize = (17 * textScale).sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    private val addressStyle = TextStyle(fontFamily = family, color = colors.label)

    private var reading: TextLayoutResult? = null
    private var readingText = ""
    private var addressLine: TextLayoutResult? = null
    private var addressWidth = 0

    fun drawLandmarks(scope: DrawScope, scale: GraphScale) = with(scope) {
        for (index in Landmarks.indices) {
            if (Landmarks[index] > scale.roofMs) continue
            val text = landmarks[index]
            val lineY = size.height - scale.heightOf(Landmarks[index].toFloat())
            val top = (lineY - text.size.height / 2f).coerceIn(0f, size.height - text.size.height)
            if (top < PingyDimens.controlsHeight.toPx()) continue
            drawRoundRect(
                color = colors.axisPlate,
                topLeft = Offset(size.width - text.size.width - 9.dp.toPx(), top),
                size = Size(text.size.width + 6.dp.toPx(), text.size.height.toFloat()),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            drawText(text, topLeft = Offset(size.width - text.size.width - 6.dp.toPx(), top))
        }
    }

    /** [color] is not part of the layout, so a colour that fades costs no new layout. */
    fun drawPlate(scope: DrawScope, text: String, color: Color) = with(scope) {
        val padX = PlatePadX.toPx()
        val padY = PlatePadY.toPx()
        val left = PlateLeft.toPx()
        val top = PingyDimens.plateMargin.toPx()
        val number = readingLayout(text)
        val name = addressLayout(addressRoom(size.width))
        drawRoundRect(
            color = colors.plate,
            topLeft = Offset(left, top),
            size = Size(
                width = maxOf(number.size.width, name.size.width) + padX * 2,
                height = number.size.height + name.size.height + padY * 2,
            ),
            cornerRadius = CornerRadius(PingyDimens.plateCorner.toPx()),
        )
        drawText(
            number,
            color = color,
            topLeft = Offset(left + padX, top + padY),
            shadow = Shadow(color = color, blurRadius = 14f),
        )
        drawText(name, topLeft = Offset(left + padX, top + padY + number.size.height))
    }

    private fun readingLayout(text: String): TextLayoutResult =
        reading?.takeIf { text == readingText }
            ?: measurer.measure(AnnotatedString(text), readingStyle, maxLines = 1).also {
                reading = it
                readingText = text
            }

    internal fun addressLayout(maxWidth: Int): TextLayoutResult =
        addressLine?.takeIf { maxWidth == addressWidth }
            ?: measureAddress(maxWidth).also {
                addressLine = it
                addressWidth = maxWidth
            }

    /** The largest size at which the whole address fits. */
    private fun measureAddress(maxWidth: Int): TextLayoutResult {
        var sp = ADDRESS_SP
        while (sp > SMALLEST_ADDRESS_SP) {
            val layout = measureAddress(sp, Constraints())
            if (layout.size.width <= maxWidth) return layout
            sp -= 0.5f
        }
        return measureAddress(SMALLEST_ADDRESS_SP, Constraints(maxWidth = maxWidth))
    }

    private fun measureAddress(sp: Float, constraints: Constraints): TextLayoutResult = measurer.measure(
        text = AnnotatedString(address),
        style = addressStyle.copy(fontSize = (sp * textScale).sp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        constraints = constraints,
    )
}
