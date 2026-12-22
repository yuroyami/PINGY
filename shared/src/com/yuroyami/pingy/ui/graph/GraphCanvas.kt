package com.yuroyami.pingy.ui.graph

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.theme.CockpitColors
import com.yuroyami.pingy.ui.theme.PingyTheme

/**
 * How far the text inside the canvas follows the font scale of the system.
 *
 * The canvas has a fixed height, so larger text would cover the graph.
 */
private const val MAX_CANVAS_FONT_SCALE = 1.35f

/** One table for every graph of the app. */
private val LocalPingColorTable = staticCompositionLocalOf { PingColorTable(CockpitColors) }

/**
 * The live graph of one target.
 *
 * [time] and [readout] are read in the draw pass, so a new frame redraws this canvas and composes
 * nothing. With [animated] off, new bars do not spring and nothing fades.
 */
@Composable
internal fun GraphCanvas(
    source: SampleSource,
    config: GraphConfig,
    time: GraphTime,
    readout: GraphReadout,
    address: String,
    modifier: Modifier = Modifier,
    rules: GraphRules = GraphRules(),
    animated: Boolean = !PingyTheme.motion.reduced,
    /** The direction of a sentence on the canvas. The graph itself always runs from left to right. */
    textDirection: LayoutDirection = LocalLayoutDirection.current,
) {
    val colors = PingyTheme.colors
    val family = PingyTheme.type.family
    val words = strings
    val table = LocalPingColorTable.current
    // The painters keep their own layouts, so the measurer needs no cache.
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val textScale = canvasTextScale(LocalDensity.current.fontScale)

    val renderer = remember(table, colors, rules) { GraphRenderer(table, colors, rules) }
    val hud = remember(measurer, family, colors, address, textScale) {
        HudPainter(measurer, family, colors, address, textScale)
    }
    val scrub = remember(measurer, family, colors, table, words, textScale, textDirection) {
        ScrubPainter(measurer, family, colors, table, words, textScale, textDirection)
    }

    // Its own layer, so a frame does not draw the panel around it again.
    Spacer(
        modifier.fillMaxSize().graphicsLayer().drawBehind {
            renderer.draw(this, config, source, time, readout, hud, scrub, animated)
        },
    )
}

internal fun canvasTextScale(fontScale: Float): Float = (MAX_CANVAS_FONT_SCALE / fontScale).coerceAtMost(1f)
