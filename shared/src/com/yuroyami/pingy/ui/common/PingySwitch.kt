package com.yuroyami.pingy.ui.common

import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.yuroyami.pingy.ui.theme.PingyTheme

/** A switch in the green of the app. It carries [name], because a screen reader stops on it and not on its row. */
@Composable
internal fun PingySwitch(name: String, checked: Boolean, onChange: (Boolean) -> Unit, scale: Float) = Switch(
    checked = checked,
    onCheckedChange = onChange,
    modifier = Modifier.scale(scale).semantics { contentDescription = name },
    colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = PingyTheme.colors.switchTrack,
    ),
)
