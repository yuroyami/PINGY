package com.yuroyami.pingy.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.LoadState
import com.yuroyami.pingy.state.Panel
import com.yuroyami.pingy.ui.theme.PingyColors
import com.yuroyami.pingy.ui.theme.PingyTheme

/** The main screen: the header with the command strip, and the panels below it. */
@Composable
fun CockpitScreen(cockpit: Cockpit, onOpenAbout: () -> Unit) {
    // The host of a new panel, until the panel is in view.
    var added by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize().cockpitBackground(PingyTheme.colors)) {
        Scaffold(
            containerColor = Color.Transparent,
            // The background goes to the edges of the window. The content stays clear of the system bars.
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { CockpitHeader(cockpit, onOpenAbout, onAdded = { added = it }) },
        ) { insets ->
            val load by cockpit.load.collectAsState()
            val panels by cockpit.panels.collectAsState()
            Column(Modifier.fillMaxSize().padding(insets)) {
                if (load is LoadState.Failed) {
                    StoreRecoveryBar(onRetry = cockpit::retryLoad, onStartFresh = cockpit::startFresh)
                }
                if (panels.isEmpty()) NoPanels(load) else CockpitPanels(cockpit, panels, added, onShown = { added = null })
            }
        }
    }
}

/** A little brand green behind the header, and darker edges. */
private fun Modifier.cockpitBackground(colors: PingyColors): Modifier = background(colors.cockpit).drawBehind {
    drawRect(
        Brush.radialGradient(
            0f to colors.brand.copy(alpha = 0.04f),
            1f to Color.Transparent,
            center = Offset(size.width * 0.16f, size.height * 0.10f),
            radius = size.width * 0.55f,
        ),
    )
    drawRect(
        Brush.radialGradient(
            0f to Color.Transparent,
            1f to colors.shade,
            center = Offset(size.width / 2f, size.height / 2f),
            radius = size.height * 0.75f,
        ),
    )
}

/** The panels with what they share: one frame clock, and their state while they are off screen. */
@Composable
private fun CockpitPanels(cockpit: Cockpit, panels: List<Panel>, added: String?, onShown: () -> Unit) {
    val states = remember(cockpit) { PanelStates(cockpit.clock) }
    LaunchedEffect(states) { states.clock.run() }
    LaunchedEffect(states, panels) { states.keepOnly(panels) }
    val settings by cockpit.settings.collectAsState()
    PanelArea(panels, settings.layout, added, onShown) { panel ->
        val actions = remember(cockpit, panel.session) { CockpitPanelActions(cockpit, panel.session) }
        CockpitPanel(panel, settings.graphStyle, states.of(panel.session), actions)
    }
}

@Composable
private fun NoPanels(load: LoadState) = Box(Modifier.fillMaxSize()) {
    when (load) {
        LoadState.Loading -> CockpitLoading()
        LoadState.FirstRun -> CockpitFirstRun()
        LoadState.Ready -> CockpitEmpty()
        is LoadState.Failed -> CockpitLoadFailed()
    }
}

/** Stays until the saved panels can be read, because nothing is saved before that. */
@Composable
private fun StoreRecoveryBar(onRetry: () -> Unit, onStartFresh: () -> Unit) {
    val s = strings
    val colors = PingyTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.faultFill)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = s.storeUnreadable,
            color = colors.faultText,
            style = PingyTheme.type.label,
            modifier = Modifier.weight(1f, fill = false),
        )
        RecoveryButton(s.storeRetry, onRetry)
        RecoveryButton(s.storeStartFresh, onStartFresh)
    }
}

@Composable
private fun RecoveryButton(label: String, onClick: () -> Unit) = Text(
    text = label,
    color = PingyTheme.colors.brand,
    style = PingyTheme.type.small,
    modifier = Modifier
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 12.dp),
)
