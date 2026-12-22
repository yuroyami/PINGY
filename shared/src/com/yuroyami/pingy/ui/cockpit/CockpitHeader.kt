package com.yuroyami.pingy.ui.cockpit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.logic.Constants
import com.yuroyami.pingy.logic.TargetParse
import com.yuroyami.pingy.logic.parseTarget
import com.yuroyami.pingy.state.AddResult
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.LoadState
import com.yuroyami.pingy.ui.common.NeonWordmark
import com.yuroyami.pingy.ui.panel.styleIcon
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme

/** The wordmark row, the command strip and the notice line. [onAdded] gets the host of a new panel. */
@Composable
internal fun CockpitHeader(cockpit: Cockpit, onOpenAbout: () -> Unit, onAdded: (host: String) -> Unit) {
    val load by cockpit.load.collectAsState()
    val settings by cockpit.settings.collectAsState()
    val notice by cockpit.notices.current.collectAsState()
    val ready = load != LoadState.Loading
    val gridFits = gridFits()
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(horizontal = PingyDimens.screenEdge),
    ) {
        WordmarkRow(
            layout = settings.layout,
            style = settings.graphStyle,
            enabled = ready,
            onOpenAbout = onOpenAbout,
            onNextLayout = { cockpit.showNextLayout(gridFits) },
            onSwitchStyle = cockpit::switchStyleOfAll,
        )
        CommandStrip(enabled = ready, presets = Constants.iplist, onAdd = { cockpit.addTyped(it, onAdded) })
        NoticeLine(notice, onDismiss = cockpit.notices::dismiss)
    }
}

/** The name of the app, which opens About, and the two buttons for all panels. */
@Composable
private fun WordmarkRow(
    layout: PanelLayout,
    style: GraphStyle,
    enabled: Boolean,
    onOpenAbout: () -> Unit,
    onNextLayout: () -> Unit,
    onSwitchStyle: () -> Unit,
) {
    val s = strings
    Row(verticalAlignment = Alignment.CenterVertically) {
        NeonWordmark(
            fontSize = 26.sp,
            modifier = Modifier
                .clickable(role = Role.Button, onClickLabel = s.openAbout, onClick = onOpenAbout)
                .semantics(mergeDescendants = true) { contentDescription = s.openAbout },
        )
        Spacer(Modifier.weight(1f))
        HeaderButton(layoutIcon(layout), s.cyclePanelLayout, enabled, onNextLayout)
        HeaderButton(
            icon = styleIcon(style),
            label = if (style == GraphStyle.MOUNTAIN_SLOPES) s.switchAllToBars else s.switchAllToRidge,
            enabled = enabled,
            onClick = onSwitchStyle,
        )
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = PingyTheme.colors.label)
    }

private fun layoutIcon(layout: PanelLayout): ImageVector = when (layout) {
    PanelLayout.COLUMN -> Icons.Filled.ViewAgenda
    PanelLayout.GRID -> Icons.Filled.GridView
    PanelLayout.PAGER -> Icons.Filled.ViewCarousel
}

internal val GraphStyle.other: GraphStyle
    get() = when (this) {
        GraphStyle.PINGLETTES -> GraphStyle.MOUNTAIN_SLOPES
        GraphStyle.MOUNTAIN_SLOPES -> GraphStyle.PINGLETTES
    }

internal fun styleNotice(style: GraphStyle): (Strings) -> String =
    if (style == GraphStyle.PINGLETTES) Strings::allPanelsBars else Strings::allPanelsRidge

/** A grid with one column looks like the stack, so it is skipped when two columns do not fit. */
internal fun PanelLayout.next(gridFits: Boolean): PanelLayout = when (this) {
    PanelLayout.COLUMN -> if (gridFits) PanelLayout.GRID else PanelLayout.PAGER
    PanelLayout.GRID -> PanelLayout.PAGER
    PanelLayout.PAGER -> PanelLayout.COLUMN
}

private fun Cockpit.showNextLayout(gridFits: Boolean) {
    val next = settings.value.layout.next(gridFits)
    setLayout(next)
    notices.post(
        when (next) {
            PanelLayout.COLUMN -> Strings::layoutStack
            PanelLayout.GRID -> Strings::layoutGrid
            PanelLayout.PAGER -> Strings::layoutPages
        },
    )
}

/** A panel with a style of its own keeps it, so the notice offers to drop those styles. */
private fun Cockpit.switchStyleOfAll() {
    val next = settings.value.graphStyle.other
    setGraphStyle(next)
    if (settings.value.panels.any { it.style != null }) {
        notices.postAction(styleNotice(next), Strings::resetPanelSettings) { clearOwnStyles() }
    } else {
        notices.post(styleNotice(next))
    }
}

/** Adds what the user typed and says what happened. True when the field has done its work. */
private fun Cockpit.addTyped(text: String, onAdded: (host: String) -> Unit): Boolean {
    val host = when (val parsed = parseTarget(text)) {
        is TargetParse.Valid -> parsed.host
        is TargetParse.Invalid -> {
            notices.post(parsed.reason::message)
            return false
        }
    }
    val result = add(host)
    notices.post {
        when (result) {
            AddResult.Added -> it.targetAdded(host)
            AddResult.Duplicate -> it.targetAlreadyMonitored(host)
            AddResult.AtCapacity -> it.panelLimitReached
        }
    }
    if (result != AddResult.Added) return false
    onAdded(host)
    return true
}
