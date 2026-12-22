package com.yuroyami.pingy.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.state.SliderScale
import com.yuroyami.pingy.state.Sliders
import com.yuroyami.pingy.ui.common.leftToRight
import com.yuroyami.pingy.ui.common.formatFloat1
import com.yuroyami.pingy.ui.common.formatTimeframe
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlin.math.roundToInt

/**
 * One step more than [Sliders.angleOfAttack] has, so the thumb stands a little beside its value.
 *
 * The right count moves the thumb on screen, so it waits for an approved picture.
 */
private const val CURVE_STEPS_TODAY = 40

/** The settings of one target. Every change takes effect at once. */
@Composable
internal fun SettingsDeck(settings: PanelSettings, address: String?, actions: PanelActions) {
    val s = strings
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        AddressRow(settings.host, address, settings.remember, actions::setRemembered)

        SettingSlider(
            name = s.settingInterval,
            value = settings.intervalMs.toFloat(),
            shown = if (settings.intervalMs <= 0L) s.intervalAdaptive else leftToRight("${settings.intervalMs}ms"),
            scale = Sliders.intervalMs,
        ) { stop -> actions.edit { it.copy(intervalMs = stop.toLong()) } }
        SettingSlider(
            name = s.settingPacket,
            value = settings.packetSize.toFloat(),
            shown = leftToRight("${settings.packetSize} B"),
            scale = Sliders.packetSize,
        ) { stop -> actions.edit { it.copy(packetSize = stop.toInt()) } }
        SettingSlider(
            name = s.settingAttack,
            value = settings.angleOfAttack,
            shown = if (settings.angleOfAttack <= 0.01f) {
                s.valueLinear
            } else {
                leftToRight(formatFloat1(settings.angleOfAttack))
            },
            scale = Sliders.angleOfAttack,
            steps = CURVE_STEPS_TODAY,
        ) { stop -> actions.edit { it.copy(angleOfAttack = stop) } }
        SettingSlider(
            name = s.settingWindow,
            value = settings.timeframeMs.toFloat(),
            shown = leftToRight(formatTimeframe(settings.timeframeMs)),
            scale = Sliders.timeframeMs,
        ) { stop -> actions.edit { it.copy(timeframeMs = stop.toLong()) } }
        SettingSlider(
            name = s.settingRoof,
            value = settings.roof.toFloat(),
            shown = leftToRight("${settings.roof}ms"),
            scale = Sliders.roof,
        ) { stop -> actions.edit { it.copy(roof = stop.toInt()) } }

        ResetAndPause(settings.host, settings.paused, actions)

        SettingSlider(
            name = s.settingHeight,
            value = settings.canvasHeightFraction,
            shown = leftToRight("${(settings.canvasHeightFraction * 100).roundToInt()}%"),
            scale = Sliders.canvasHeightFraction,
        ) { stop -> actions.edit { it.copy(canvasHeightFraction = stop) } }
    }
}

/** The host with the address behind it, and the switch that keeps the panel for the next start. */
@Composable
private fun AddressRow(host: String, address: String?, remembered: Boolean, onRemember: (Boolean) -> Unit) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = leftToRight(if (address == null || address == host) host else "$host ($address)"),
            color = colors.label,
            style = type.tiny,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text(text = s.remember, color = colors.label, letterSpacing = 1.2.sp, style = type.tiny)
        Switch(
            checked = remembered,
            onCheckedChange = onRemember,
            modifier = Modifier.scale(0.62f).semantics { contentDescription = s.remember },
            colors = SwitchDefaults.colors(checkedTrackColor = colors.switchTrack),
        )
    }
}

@Composable
private fun ResetAndPause(host: String, paused: Boolean, actions: PanelActions) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = s.resetPanelSettings,
            color = colors.brand,
            style = type.small,
            modifier = Modifier
                .weight(1f, fill = false)
                .clickable(role = Role.Button, onClick = actions::resetTuning)
                .padding(vertical = 14.dp, horizontal = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (paused) s.resumeTarget(host) else s.pauseTarget(host),
            color = colors.brand,
            style = type.small,
            textAlign = TextAlign.End,
            modifier = Modifier
                .clickable(role = Role.Button) { actions.setPaused(!paused) }
                .padding(vertical = 14.dp, horizontal = 4.dp),
        )
    }
}

/** Name, slider and value. [onStop] gets the stop of [scale] that is nearest to the thumb. */
@Composable
private fun SettingSlider(
    name: String,
    value: Float,
    shown: String,
    scale: SliderScale,
    steps: Int = scale.steps,
    onStop: (Float) -> Unit,
) {
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    val thumb = remember(scale, steps) { SliderState(scale.thumb(value), steps, scale.range) }
    thumb.value = scale.thumb(value)
    Row(
        Modifier.fillMaxWidth().heightIn(min = PingyDimens.touchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            color = colors.label,
            style = type.label,
            maxLines = 2,
            modifier = Modifier.weight(0.3f),
        )
        Slider(
            state = thumb,
            onValueChange = { onStop(scale.stop(it)) },
            modifier = Modifier.weight(1f).semantics {
                contentDescription = name
                stateDescription = shown
            },
            colors = SliderDefaults.colors(
                thumbColor = colors.slider,
                activeTrackColor = colors.slider,
                inactiveTrackColor = colors.slider.copy(alpha = 0.25f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(
            text = shown,
            color = colors.text,
            style = type.label,
            maxLines = 2,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.3f),
        )
    }
}
