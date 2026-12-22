package com.yuroyami.pingy.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.ProbeFault
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.ui.common.formatRtt
import com.yuroyami.pingy.ui.common.leftToRight
import com.yuroyami.pingy.ui.graph.GraphCanvas
import com.yuroyami.pingy.ui.graph.GraphConfig
import com.yuroyami.pingy.ui.graph.GraphReadout
import com.yuroyami.pingy.ui.graph.graphGestures
import com.yuroyami.pingy.ui.theme.PingyColors
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme
import com.yuroyami.pingy.ui.theme.readablePingColor
import kotlin.math.roundToInt

/** The number stays readable, but it does not look live any more. */
private const val OLD_READING_ALPHA = 0.45f

/**
 * One target: its graph, the buttons on the graph, and the deck below it.
 *
 * A new sample composes the plate with the reading and the open deck, and nothing else here.
 */
@Composable
internal fun PanelCard(
    settings: PanelSettings,
    style: GraphStyle,
    state: PanelUiState,
    actions: PanelActions,
    modifier: Modifier = Modifier,
) {
    val colors = PingyTheme.colors
    val reducedMotion = PingyTheme.motion.reduced
    val status by state.status.collectAsState()
    val deck by state.deck.collectAsState()
    val paused = status.phase == ProbePhase.PAUSED
    val config = GraphConfig(style, settings.roof, settings.angleOfAttack, settings.timeframeMs)

    val windowMs by rememberUpdatedState(config.windowMs)
    LaunchedEffect(state, reducedMotion) { state.watch(reducedMotion) { windowMs } }

    val chassis = RoundedCornerShape(PingyDimens.chassisCorner)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = PingyDimens.screenEdge, vertical = 8.dp)
            .clip(chassis)
            .border(PingyDimens.hairline, colors.chassisBorder, chassis),
    ) {
        // The message lies on the graph, so nothing moves when it comes or goes.
        Box(contentAlignment = Alignment.BottomStart) {
            PanelGraph(
                config = config,
                state = state,
                actions = actions,
                paused = paused,
                fault = status.fault,
                deck = deck,
                modifier = Modifier.height(windowHeight() * settings.canvasHeightFraction),
            )
            status.fault?.let { FaultStrip(it) }
        }
        PanelDeck(deck, settings, status.address, state, actions)
    }
}

/** The height of the window. It changes with the window and with nothing else. */
@Composable
private fun windowHeight() = LocalWindowInfo.current.let { window ->
    remember(window) { derivedStateOf { window.containerDpSize.height } }.value
}

/** Says what is wrong on this device. A screen reader speaks it as soon as it appears. */
@Composable
private fun FaultStrip(fault: ProbeFault) {
    val colors = PingyTheme.colors
    val message = fault.kind.message(strings)
    Text(
        text = if (fault.errno > 0) "$message (errno ${fault.errno})" else message,
        color = colors.faultText,
        style = PingyTheme.type.label,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.chip)
            .background(colors.faultFill)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * The graph with the buttons on it. To a screen reader it is one element with a summary and actions.
 *
 * Time runs from left to right in every language, so the graph and its buttons do not mirror.
 */
@Composable
private fun PanelGraph(
    config: GraphConfig,
    state: PanelUiState,
    actions: PanelActions,
    paused: Boolean,
    fault: ProbeFault?,
    deck: Deck,
    modifier: Modifier,
) {
    val s = strings
    val textDirection = LocalLayoutDirection.current
    Box(
        modifier
            .fillMaxWidth()
            // No live region, because the summary changes several times a second.
            .focusable()
            .semantics(mergeDescendants = true) {
                // This block runs again when the reading or the statistics change. Nothing composes.
                contentDescription =
                    panelSummary(state.host, paused, fault, state.reading, state.stats, config.windowMs, s)
                graphActions(s, state.host, paused, deck, actions)
            },
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            GraphWithReading(
                config = config,
                state = state,
                paused = paused,
                textDirection = textDirection,
                modifier = Modifier
                    .onVisibilityChanged(minFractionVisible = 0f) { state.view.onScreen = it }
                    .graphGestures(state.view, onTap = actions::toggleDeck),
            )
            PanelControls(
                host = state.host,
                style = config.style,
                deck = deck,
                actions = actions,
                modifier = Modifier.align(AbsoluteAlignment.TopRight),
            )
        }
    }
}

/**
 * What the gestures on the graph do, for a user who cannot make them. The list of samples stands in for
 * the finger that moves over the graph.
 */
private fun SemanticsPropertyReceiver.graphActions(
    s: Strings,
    host: String,
    paused: Boolean,
    deck: Deck,
    actions: PanelActions,
) {
    fun run(action: () -> Unit): Boolean {
        action()
        return true
    }
    // The system has its own words for these two.
    if (deck == Deck.CLOSED) expand { run(actions::toggleDeck) } else collapse { run(actions::toggleDeck) }
    customActions = listOf(
        CustomAccessibilityAction(s.inspectSamples) {
            run { if (deck != Deck.SAMPLES) actions.switchDeck(Deck.SAMPLES) }
        },
        CustomAccessibilityAction(if (paused) s.resumeTarget(host) else s.pauseTarget(host)) {
            run { actions.setPaused(!paused) }
        },
    )
}

/** The canvas and the text of its plate. This is the only part of the graph that a new reading composes. */
@Composable
private fun GraphWithReading(
    config: GraphConfig,
    state: PanelUiState,
    paused: Boolean,
    textDirection: LayoutDirection,
    modifier: Modifier,
) {
    val colors = PingyTheme.colors
    val reading = state.reading
    val text = rememberUpdatedState(if (paused) strings.paused else reading?.let { plateText(it) })
    val color = animateColorAsState(
        targetValue = if (paused) colors.label else plateColor(reading, colors),
        animationSpec = PingyTheme.motion.tween(300),
    )
    val readout = remember(text, color) {
        object : GraphReadout {
            override val text: String? get() = text.value
            override val color: Color get() = color.value
        }
    }
    GraphCanvas(
        source = state.view,
        config = config,
        time = state.view,
        readout = readout,
        address = state.host,
        modifier = modifier,
        textDirection = textDirection,
    )
}

/** A fault on this device has its own sign, because the target did nothing wrong. Null hides the plate. */
@Composable
internal fun plateText(reading: Reading): String? = when (reading.kind) {
    PingKind.REPLY -> reading.rttMs?.let { leftToRight("${formatRtt(it)} ms") }
    PingKind.TIMEOUT -> "×"
    PingKind.LOCAL_FAULT -> "!"
    PingKind.INTERRUPTED, PingKind.UNOBSERVED -> "?"
    PingKind.PENDING -> null
}

private fun plateColor(reading: Reading?, colors: PingyColors): Color = when (reading?.kind) {
    PingKind.REPLY -> reading.rttMs?.let { readablePingColor(it.roundToInt()) }
        ?.copy(alpha = if (reading.isOld) OLD_READING_ALPHA else 1f)
        ?: colors.label
    PingKind.TIMEOUT, PingKind.LOCAL_FAULT -> colors.fault
    else -> colors.label
}
