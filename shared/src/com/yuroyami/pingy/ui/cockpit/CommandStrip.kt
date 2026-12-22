package com.yuroyami.pingy.ui.cockpit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme

/**
 * The field for a new target, its preset list, and the Add button.
 *
 * [onAdd] gets the text and returns true when the field should be empty again.
 */
@Composable
internal fun CommandStrip(enabled: Boolean, presets: List<String>, onAdd: (String) -> Boolean) {
    var text by rememberSaveable { mutableStateOf("") }
    var presetsOpen by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val add = {
        presetsOpen = false
        // The Go key of the keyboard comes here too, also before the saved panels are read.
        if (enabled && onAdd(text)) {
            text = ""
            // The keyboard covers the panel that was just added.
            keyboard?.hide()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        var stripSize by remember { mutableStateOf(IntSize.Zero) }
        Box(Modifier.weight(1f)) {
            TargetField(
                text = text,
                onTextChange = { text = it },
                onGo = add,
                presetsOpen = presetsOpen,
                onTogglePresets = { presetsOpen = !presetsOpen },
                modifier = Modifier.onSizeChanged { stripSize = it },
            )
            PresetMenu(
                open = presetsOpen,
                presets = presets,
                current = text.trim(),
                stripSize = stripSize,
                onPick = {
                    text = it
                    presetsOpen = false
                },
                onDismiss = { presetsOpen = false },
            )
        }
        AddButton(enabled, onClick = add)
    }
}

/** The strip. Its bottom corners turn square while the preset list hangs under it. */
@Composable
private fun TargetField(
    text: String,
    onTextChange: (String) -> Unit,
    onGo: () -> Unit,
    presetsOpen: Boolean,
    onTogglePresets: () -> Unit,
    modifier: Modifier,
) {
    val s = strings
    val colors = PingyTheme.colors
    val bottomCorner by animateDpAsState(
        targetValue = if (presetsOpen) 0.dp else PingyDimens.stripCorner,
        animationSpec = PingyTheme.motion.tween(200),
    )
    Surface(
        modifier = Modifier.fillMaxWidth().then(modifier),
        shape = RoundedCornerShape(PingyDimens.stripCorner, PingyDimens.stripCorner, bottomCorner, bottomCorner),
        color = colors.strip,
        border = BorderStroke(PingyDimens.hairline, colors.stripBorder),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                modifier = Modifier.weight(1f).semantics { contentDescription = s.targetFieldDescription },
                singleLine = true,
                value = text,
                onValueChange = onTextChange,
                label = { Text(s.targetFieldLabel, fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { onGo() }),
                textStyle = PingyTheme.type.field.copy(color = colors.brand),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = colors.brand,
                ),
            )
            PresetsButton(presetsOpen, onTogglePresets)
        }
    }
}

@Composable
private fun PresetsButton(open: Boolean, onClick: () -> Unit) {
    val angle by animateFloatAsState(if (open) 180f else 0f, PingyTheme.motion.tween(220))
    IconButton(onClick) {
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = strings.presetTargets,
            tint = PingyTheme.colors.faint,
            modifier = Modifier.rotate(angle),
        )
    }
}

@Composable
private fun AddButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = PingyTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.padding(start = 10.dp).size(52.dp),
        shape = CircleShape,
        color = if (enabled) colors.brand else colors.stripBorder,
        shadowElevation = 10.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, contentDescription = strings.addTarget, tint = colors.onBrand)
        }
    }
}
