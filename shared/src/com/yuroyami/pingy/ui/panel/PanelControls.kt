package com.yuroyami.pingy.ui.panel

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme

/** The four buttons on the graph: style, recent samples, settings and remove. They lie on one dark plate. */
@Composable
internal fun PanelControls(
    host: String,
    style: GraphStyle,
    deck: Deck,
    actions: PanelActions,
    modifier: Modifier = Modifier,
) {
    val s = strings
    val plate = PingyTheme.colors.controlPlate
    Row(
        modifier.padding(end = PingyDimens.plateMargin).drawBehind {
            val plateWidth = (PingyDimens.controlsWidth - PingyDimens.plateMargin).toPx()
            drawRoundRect(
                color = plate,
                topLeft = Offset(size.width - plateWidth, PingyDimens.plateMargin.toPx()),
                size = Size(plateWidth, (PingyDimens.controlsHeight - PingyDimens.plateMargin).toPx()),
                cornerRadius = CornerRadius(PingyDimens.plateCorner.toPx()),
            )
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ControlButton(styleIcon(style), s.switchPanelStyle, onClick = actions::switchStyle)
        DeckButton(Icons.AutoMirrored.Filled.List, s.inspectSamples, Deck.SAMPLES, deck, actions)
        DeckButton(Icons.Filled.Settings, s.panelSettings, Deck.SETTINGS, deck, actions)
        ControlButton(Icons.Filled.Close, s.removeTarget(host), onClick = actions::remove)
    }
}

/** The style that a tap switches to, not the style now. */
internal fun styleIcon(style: GraphStyle): ImageVector = when (style) {
    GraphStyle.MOUNTAIN_SLOPES -> Icons.Filled.BarChart
    GraphStyle.PINGLETTES -> Icons.AutoMirrored.Filled.ShowChart
}

/** Opens [content] in the deck. It is lit, and a screen reader calls it selected, while the deck shows it. */
@Composable
private fun DeckButton(icon: ImageVector, label: String, content: Deck, deck: Deck, actions: PanelActions) {
    val isOpen = deck == content
    ControlButton(icon, label, Modifier.semantics { selected = isOpen }, isLit = isOpen) { actions.switchDeck(content) }
}

/** The icon is small. The area that a finger presses is not. */
@Composable
private fun ControlButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    isLit: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = PingyTheme.colors
    IconButton(onClick, modifier.size(PingyDimens.touchTarget)) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isLit) colors.brand else colors.graphControl,
            modifier = Modifier.size(PingyDimens.graphControlIcon),
        )
    }
}
