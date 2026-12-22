package com.yuroyami.pingy.ui.panel

import androidx.compose.runtime.Stable
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSettings

/** What a user can do with one panel. */
@Stable
internal interface PanelActions {
    fun toggleDeck()

    /** Shows [content] in the deck, or the statistics when the deck shows [content] already. */
    fun switchDeck(content: Deck)

    /** Bars become a ridge, and a ridge becomes bars. */
    fun switchStyle()

    fun edit(change: (PanelSettings) -> PanelSettings)

    fun setPaused(paused: Boolean)

    /** Puts every slider back to its default. */
    fun resetTuning()

    /** With [on], the panel comes back when the app starts again. */
    fun setRemembered(on: Boolean)

    fun remove()
}
