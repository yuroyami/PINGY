package com.yuroyami.pingy.ui.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.ui.common.leftToRight
import com.yuroyami.pingy.ui.common.formatFloat1
import com.yuroyami.pingy.ui.common.formatRtt
import com.yuroyami.pingy.ui.theme.PingyColors
import com.yuroyami.pingy.ui.theme.PingyTheme
import com.yuroyami.pingy.ui.theme.lossColor
import com.yuroyami.pingy.ui.theme.readablePingColor
import kotlin.math.roundToInt

/** The statistics of the time on the graph, with an explanation one tap away. */
@Composable
internal fun StatsDeck(stats: PanelStats) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    var helpOpen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp)) {
        BasicText(
            text = statsLine(stats, s, colors, LocalLayoutDirection.current),
            // A narrow panel first gets smaller text, then a second line.
            maxLines = 2,
            style = type.statsStrip.copy(color = colors.text),
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 15.sp, stepSize = 0.25.sp),
        )
        Text(
            text = s.whatDoTheseMean,
            color = colors.label,
            style = type.label,
            modifier = Modifier
                .clickable(role = Role.Button) { helpOpen = !helpOpen }
                .padding(vertical = 12.dp, horizontal = 4.dp),
        )
        if (helpOpen) StatsHelp()
    }
}

@Composable
private fun StatsHelp() {
    val s = strings
    Column(Modifier.padding(bottom = 8.dp)) {
        listOf(s.helpAverage, s.helpJitter, s.helpLoss, s.helpGone, s.helpPending).forEach { line ->
            Text(
                text = line,
                color = PingyTheme.colors.text,
                lineHeight = 15.sp,
                style = PingyTheme.type.label,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

/** Shows that there is no value. */
private const val NOTHING = "—"

/** All five statistics as one text, so that they shrink and wrap together. [line] is the layout direction. */
internal fun statsLine(stats: PanelStats, s: Strings, colors: PingyColors, line: LayoutDirection): AnnotatedString =
    AnnotatedString.Builder().apply {
        fun name(text: String) = withStyle(
            SpanStyle(colors.label, fontSize = 0.72.em, letterSpacing = 0.09.em, fontWeight = FontWeight.Medium),
        ) { append(text) }

        fun value(text: String?, color: Color, glows: Boolean = false) = withStyle(
            SpanStyle(
                color = color,
                fontWeight = FontWeight.Bold,
                shadow = if (glows) Shadow(color, blurRadius = 12f) else null,
            ),
        ) { append(text?.let { leftToRight(it, line) } ?: NOTHING) }

        /** Grey without a value, plain up to [harmless], then a colour that glows. */
        fun share(percent: Float?, harmless: Float, text: String?) = when {
            percent == null -> value(null, colors.label)
            percent <= harmless -> value(text, colors.text)
            else -> value(text, lossColor(percent), glows = true)
        }

        name("${s.statAverage} ")
        value(
            text = stats.average?.let { "${formatRtt(it)}ms" },
            color = stats.average?.let { readablePingColor(it.roundToInt()) } ?: colors.label,
            glows = stats.average != null,
        )
        name("  ${s.statJitter} ")
        value(stats.jitter?.let(::formatRtt), colors.text)
        name("  ${s.statLoss} ")
        share(
            percent = stats.lossPercent,
            harmless = 0.001f,
            text = stats.lossPercent?.let { "${formatFloat1(it)}% (${stats.lost}/${stats.sent})" },
        )
        name("  ${s.statGone} ")
        share(stats.gonePercent, harmless = 0.05f, text = stats.gonePercent?.let { "${formatFloat1(it)}%" })
        name("  ${s.statRange} ")
        value(
            text = if (stats.best != null && stats.worst != null) {
                "${formatRtt(stats.best)}–${formatRtt(stats.worst)}ms"
            } else {
                null
            },
            color = colors.text,
        )
    }.toAnnotatedString()
