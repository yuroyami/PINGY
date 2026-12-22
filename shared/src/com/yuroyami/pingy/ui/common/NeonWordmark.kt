package com.yuroyami.pingy.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.ui.theme.PingyTheme

/** The name of the app in neon: a black outline, and the glowing letters on top of it. */
@Composable
internal fun NeonWordmark(fontSize: TextUnit, modifier: Modifier = Modifier) {
    val colors = PingyTheme.colors
    val family = PingyTheme.type.family
    Box(modifier) {
        Text(
            text = "PINGY",
            letterSpacing = 1.sp,
            style = TextStyle(
                color = Color.Black,
                drawStyle = Stroke(miter = 0f, width = 5f, join = StrokeJoin.Round),
                fontFamily = family,
                fontSize = fontSize,
            ),
        )
        Text(
            text = "PINGY",
            letterSpacing = 1.sp,
            style = TextStyle(
                brush = Brush.linearGradient(listOf(colors.brandGlint, colors.brand, colors.brandGlint)),
                shadow = Shadow(color = colors.brand, offset = Offset(1f, 1f), blurRadius = 12f),
                fontFamily = family,
                fontSize = fontSize,
            ),
        )
    }
}
