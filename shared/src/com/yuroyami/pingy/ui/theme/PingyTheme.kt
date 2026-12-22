package com.yuroyami.pingy.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import org.jetbrains.compose.resources.Font
import pingy.shared.generated.resources.Inter_Regular
import pingy.shared.generated.resources.Res

/** Provides the colours, the text styles, the timing and the Material theme. It loads the font once. */
@Composable
fun PingyTheme(reduceMotion: Boolean, content: @Composable () -> Unit) {
    val inter = Font(Res.font.Inter_Regular)
    val type = remember(inter) { PingyType(FontFamily(inter)) }
    val motion = remember(reduceMotion) { Motion(reduceMotion) }
    CompositionLocalProvider(
        LocalPingyColors provides CockpitColors,
        LocalPingyType provides type,
        LocalMotion provides motion,
    ) {
        MaterialTheme(colorScheme = CockpitColors.material, content = content)
    }
}

/** The tokens at the current place in the tree. */
object PingyTheme {
    val colors: PingyColors @Composable @ReadOnlyComposable get() = LocalPingyColors.current
    val type: PingyType @Composable @ReadOnlyComposable get() = LocalPingyType.current
    val motion: Motion @Composable @ReadOnlyComposable get() = LocalMotion.current
}
