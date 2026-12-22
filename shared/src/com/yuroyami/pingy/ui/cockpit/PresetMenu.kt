package com.yuroyami.pingy.ui.cockpit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme

/**
 * The preset targets. The list hangs under the command strip and covers the panels, so nothing moves.
 *
 * [stripSize] is the size of the strip in pixels, and [current] is the text in its field.
 */
@Composable
internal fun PresetMenu(
    open: Boolean,
    presets: List<String>,
    current: String,
    stripSize: IntSize,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = open
    if (!visible.currentState && !visible.targetState) return
    val motion = PingyTheme.motion
    val density = LocalDensity.current
    Popup(
        alignment = Alignment.TopStart,
        // The list covers the bottom line of the strip, so both look like one surface.
        offset = IntOffset(0, stripSize.height - with(density) { PingyDimens.hairline.roundToPx() }),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = motion.enter(expandVertically(tween(240)) + fadeIn(tween(180))),
            exit = motion.exit(shrinkVertically(tween(200)) + fadeOut(tween(120))),
        ) {
            PresetList(open, presets, current, onPick, Modifier.width(with(density) { stripSize.width.toDp() }))
        }
    }
}

@Composable
private fun PresetList(
    open: Boolean,
    presets: List<String>,
    current: String,
    onPick: (String) -> Unit,
    modifier: Modifier,
) {
    val colors = PingyTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(bottomStart = PingyDimens.stripCorner, bottomEnd = PingyDimens.stripCorner),
        color = colors.strip,
        border = BorderStroke(PingyDimens.hairline, colors.stripBorder),
    ) {
        Column(
            Modifier
                .padding(bottom = 8.dp)
                // Large text makes the list longer than a small screen, so it scrolls.
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState())
                .selectableGroup(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .height(PingyDimens.hairline)
                    .background(colors.stripBorder.copy(alpha = 0.6f)),
            )
            presets.forEachIndexed { index, host ->
                PresetRow(host, selected = host == current, open = open, delayMs = 24 * index) { onPick(host) }
            }
        }
    }
}

/** [delayMs] makes the rows appear one after the other. */
@Composable
private fun PresetRow(host: String, selected: Boolean, open: Boolean, delayMs: Int, onClick: () -> Unit) {
    val s = strings
    val colors = PingyTheme.colors
    val alpha by animateFloatAsState(if (open) 1f else 0f, PingyTheme.motion.tween(160, delayMs))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { if (selected) stateDescription = s.currentlySelected }
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Box(Modifier.size(6.dp).background(colors.brand.copy(alpha = 0.8f * alpha), CircleShape))
        Text(
            text = host,
            modifier = Modifier.padding(start = 12.dp),
            color = colors.title.copy(alpha = alpha),
            style = PingyTheme.type.row,
        )
    }
}
