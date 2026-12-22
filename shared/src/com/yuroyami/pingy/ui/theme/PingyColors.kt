package com.yuroyami.pingy.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Every fixed colour of the app. The latency scale is separate, in [pingColor]. */
@Immutable
class PingyColors(
    // Surfaces.
    val cockpit: Color,
    val strip: Color,
    val stripBorder: Color,
    val statsDeck: Color,
    val settingsDeck: Color,
    val chassisBorder: Color,
    /** The line between the graph and the deck. */
    val deckSeam: Color,
    /** Darkens the edges of the cockpit. */
    val shade: Color,

    // Brand and controls.
    val brand: Color,
    val brandGlint: Color,
    val onBrand: Color,
    val switchTrack: Color,
    val slider: Color,
    val graphControl: Color,

    // Text.
    val title: Color,
    val text: Color,
    val label: Color,
    val faint: Color,
    val notice: Color,

    // Problems.
    val fault: Color,
    val faultText: Color,
    val faultFill: Color,

    // The graph.
    val graphTop: Color,
    val graphBottom: Color,
    val graphShade: Color,
    /** The grid, the latency lines and the marks of the finger, each with its own opacity. */
    val graphLine: Color,
    val axisText: Color,
    val peakLine: Color,
    /** Under the reading. */
    val plate: Color,
    /** Under the buttons on the graph. */
    val controlPlate: Color,
    /** Under the number of a latency line. */
    val axisPlate: Color,
    val chip: Color,
    val chipText: Color,
    /** Neutral that a waiting probe is washed toward, so it looks provisional. */
    val pending: Color,

    /** What the Material components use for the colours that no caller sets. */
    val material: ColorScheme,
)

/** The one look of the app. */
val CockpitColors = PingyColors(
    cockpit = Color(0xFF0B0E13),
    strip = Color(0xFF131820),
    stripBorder = Color(0xFF2A3442),
    statsDeck = Color(0xFF14181E),
    settingsDeck = Color(0xFF1B212B),
    chassisBorder = Color.White,
    deckSeam = Color.White.copy(alpha = 0.20f),
    shade = Color(0x66000000),

    brand = Color(0xFF5CFF7F),
    brandGlint = Color(0xFF64F4FF),
    onBrand = Color(0xFF07130B),
    switchTrack = Color(0xFF5CC85A),
    slider = Color(0xFF00C1D5),
    graphControl = Color.White.copy(alpha = 0.72f),

    title = Color(0xFFD8E2EC),
    text = Color(0xFFC9D2DD),
    label = Color(0xFF8A95A3),
    faint = Color(0xFF7C8794),
    notice = Color(0xFF9FE0B8),

    fault = Color(0xFFFF5252),
    faultText = Color(0xFFFF8A80),
    faultFill = Color(0x33FF5252),

    graphTop = Color(0xFF161C2A),
    graphBottom = Color(0xFF0A0D13),
    graphShade = Color(0x59000000),
    graphLine = Color.White,
    axisText = Color(200, 200, 220, 170),
    peakLine = Color(0xFFE2E8EF),
    plate = Color(0xE6101010),
    controlPlate = Color(0xD9101010),
    axisPlate = Color(0xA6101010),
    chip = Color(0xE6141414),
    chipText = Color.White,
    pending = Color(0xFF8A95A3),

    material = darkColorScheme(
        primary = Color(0xFF5CFF7F),
        onSurfaceVariant = Color(0xFF8A95A3),
        outline = Color(0xFF8A95A3),
        surfaceContainerHighest = Color(0xFF2A3442),
    ),
)

internal val LocalPingyColors = staticCompositionLocalOf { CockpitColors }
