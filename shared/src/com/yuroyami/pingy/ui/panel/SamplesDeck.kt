package com.yuroyami.pingy.ui.panel

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.ui.common.leftToRight
import com.yuroyami.pingy.ui.common.formatRtt
import com.yuroyami.pingy.ui.common.formatShortAge
import com.yuroyami.pingy.ui.theme.PingyTheme
import com.yuroyami.pingy.ui.theme.readablePingColor
import kotlin.math.roundToInt

/** The newest samples as a list, for users who cannot drag a finger over the graph. */
@Composable
internal fun SamplesDeck(samples: List<RecentSample>) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .heightIn(max = 260.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = s.inspectSamples,
            color = colors.label,
            style = type.label,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        if (samples.isEmpty()) Text(s.a11yNoProbesSent, color = colors.label, style = type.small)
        // The key keeps the focus on the same sample while newer ones arrive above it.
        samples.forEach { key(it.index) { SampleRow(it) } }
    }
}

/** One stop for the keyboard and one sentence for a screen reader. */
@Composable
private fun SampleRow(sample: RecentSample) {
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    val outcome = sample.outcome
    val rttMs = if (outcome.kind == PingKind.REPLY) outcome.rttUs / 1_000.0 else null
    val name = outcomeName(outcome, s)
    val value = rttMs?.let { "${formatRtt(it)}ms" } ?: "—"
    val age = formatShortAge(sample.ageMs)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusable()
            .semantics(mergeDescendants = true) { contentDescription = s.sampleRow(name, value, age) }
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            color = when (outcome.kind) {
                PingKind.REPLY -> readablePingColor(rttMs?.roundToInt() ?: 0)
                PingKind.TIMEOUT, PingKind.LOCAL_FAULT -> colors.fault
                PingKind.PENDING, PingKind.INTERRUPTED, PingKind.UNOBSERVED -> colors.label
            },
            style = type.small,
        )
        Text(
            text = "${leftToRight(value)}  ·  ${leftToRight(age)}",
            color = colors.text,
            style = type.small,
        )
    }
}

/** What became of a probe, in the language of the user. */
internal fun outcomeName(outcome: Outcome, s: Strings): String = when (outcome.kind) {
    PingKind.REPLY -> s.inspectReply
    PingKind.PENDING -> s.inspectInFlight
    PingKind.TIMEOUT -> s.inspectTimeout
    PingKind.INTERRUPTED -> s.inspectInterrupted
    PingKind.UNOBSERVED -> s.inspectUnobserved
    PingKind.LOCAL_FAULT -> outcome.fault?.message(s) ?: s.inspectInterrupted
}
