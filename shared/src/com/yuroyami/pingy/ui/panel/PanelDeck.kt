package com.yuroyami.pingy.ui.panel

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.delay

/** The list of samples counts its ages up once a second. */
private const val AGES_EVERY_MS = 1_000L

/** Below the graph, in the same frame: the statistics, the settings or the recent samples. */
@Composable
internal fun PanelDeck(
    deck: Deck,
    settings: PanelSettings,
    address: String?,
    state: PanelUiState,
    actions: PanelActions,
) {
    val colors = PingyTheme.colors
    val motion = PingyTheme.motion
    AnimatedVisibility(
        visible = deck != Deck.CLOSED,
        enter = motion.enter(slideInVertically() + fadeIn()),
        exit = motion.exit(shrinkVertically() + fadeOut()),
    ) {
        val content = lastOpen(deck)
        val color by animateColorAsState(
            targetValue = if (content == Deck.SETTINGS) colors.settingsDeck else colors.statsDeck,
            animationSpec = motion.settle(),
        )
        Column(Modifier.fillMaxWidth().background(color)) {
            Box(Modifier.fillMaxWidth().height(PingyDimens.hairline).background(colors.deckSeam))
            AnimatedContent(
                targetState = content,
                transitionSpec = {
                    val enter = fadeIn(tween(220, delayMillis = 90)) +
                        scaleIn(tween(220, delayMillis = 90), initialScale = 0.92f)
                    motion.swap(enter togetherWith fadeOut(tween(90)))
                },
            ) { shown ->
                when (shown) {
                    Deck.SETTINGS -> SettingsDeck(settings, address, actions)
                    Deck.SAMPLES -> LiveSamples(state)
                    Deck.STATISTICS, Deck.CLOSED -> LiveStats(state)
                }
            }
        }
    }
}

/** What the deck shows. While it closes, that is still what it showed before. */
@Composable
private fun lastOpen(deck: Deck): Deck {
    val memory = remember { DeckMemory() }
    if (deck != Deck.CLOSED) memory.content = deck
    return memory.content
}

private class DeckMemory {
    var content = Deck.STATISTICS
}

// Each of these reads what changes by itself, so a change composes only the content of the deck.

@Composable
private fun LiveStats(state: PanelUiState) = StatsDeck(state.stats)

@Composable
private fun LiveSamples(state: PanelUiState) {
    var samples by remember(state) { mutableStateOf(state.recentSamples()) }
    LaunchedEffect(state) {
        while (true) {
            delay(AGES_EVERY_MS)
            samples = state.recentSamples()
        }
    }
    SamplesDeck(samples)
}
