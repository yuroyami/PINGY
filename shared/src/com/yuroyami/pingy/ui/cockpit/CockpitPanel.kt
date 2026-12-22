package com.yuroyami.pingy.ui.cockpit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.Panel
import com.yuroyami.pingy.state.PanelSession
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.ui.graph.FrameClock
import com.yuroyami.pingy.ui.panel.PanelActions
import com.yuroyami.pingy.ui.panel.PanelCard
import com.yuroyami.pingy.ui.panel.PanelUiState

/** One panel in the style of its own settings, or in [cockpitStyle] when it has none. */
@Composable
internal fun CockpitPanel(panel: Panel, cockpitStyle: GraphStyle, state: PanelUiState, actions: PanelActions) =
    PanelCard(panel.settings, panel.settings.style ?: cockpitStyle, state, actions)

/** The state of every panel, also of those that the list does not compose now. */
@Stable
internal class PanelStates(core: CoreClock) {
    val clock = FrameClock(core)
    private val states = HashMap<PanelSession, PanelUiState>()

    fun of(session: PanelSession): PanelUiState = states.getOrPut(session) { PanelUiState(session, clock) }

    /** Forgets every panel that is not one of [panels]. */
    fun keepOnly(panels: List<Panel>) {
        states.keys.retainAll(panels.mapTo(HashSet()) { it.session })
    }
}

/** Does what a user asks of one panel, and says so in the notice line. */
internal class CockpitPanelActions(private val cockpit: Cockpit, private val session: PanelSession) : PanelActions {
    private val host = session.host

    override fun toggleDeck() = session.toggleDeck()

    override fun switchDeck(content: Deck) = session.switchDeck(content)

    override fun switchStyle() {
        val settings = cockpit.settings.value
        val own = settings.panels.find { it.host == host } ?: return
        val next = (own.style ?: settings.graphStyle).other
        cockpit.edit(host) { it.copy(style = next) }
        cockpit.notices.post(styleNotice(next))
    }

    override fun edit(change: (PanelSettings) -> PanelSettings) = cockpit.edit(host, change)

    override fun setPaused(paused: Boolean) = cockpit.setPaused(host, paused)

    override fun resetTuning() = cockpit.resetTuning(host)

    override fun setRemembered(on: Boolean) {
        cockpit.edit(host) { it.copy(remember = on) }
        cockpit.notices.post { if (on) it.willReturnNextLaunch(host) else it.willNotReturnNextLaunch(host) }
    }

    override fun remove() = cockpit.remove(host)
}
