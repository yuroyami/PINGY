package com.yuroyami.pingy.ui.panel

import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PingKind
import com.yuroyami.pingy.probe.ProbeFault
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/** The sentence that a screen reader says for a graph. */
class PanelSummaryTest {

    @Test
    fun a_fault_on_this_device_is_not_called_a_timeout() {
        val text = summary(reading = Reading(PingKind.LOCAL_FAULT, null))
        assertFalse(EnStrings.a11yLatestTimedOut in text, text)
        assertContains(text, EnStrings.a11yLatestFault)
    }

    @Test
    fun probes_in_the_air_were_sent() {
        val text = summary(stats = PanelStats(waiting = 2))
        assertFalse(EnStrings.a11yNoProbesSent in text, text)
        assertContains(text, EnStrings.a11yPendingProbes(2))
    }

    @Test
    fun without_any_probe_it_says_so() = assertContains(summary(), EnStrings.a11yNoProbesSent)

    @Test
    fun interrupted_probes_are_no_loss() {
        val text = summary(Reading(PingKind.REPLY, 12.0), PanelStats(sent = 4, lost = 1, interrupted = 2))
        assertContains(text, EnStrings.a11ySentLost(4, 1))
        assertContains(text, EnStrings.a11yInterrupted(2))
    }

    @Test
    fun the_state_comes_before_the_reading() {
        val fault = ProbeFault(LocalFault.RESOLVE_FAILED)
        val text = panelSummary("host", true, fault, Reading(PingKind.REPLY, 12.0), PanelStats.EMPTY, 5_000, EnStrings)
        val order = listOf("host", EnStrings.paused, EnStrings.faultResolveFailed, EnStrings.a11yLatestRtt(12))
        assertContains(text, order.joinToString(". "))
    }

    private fun summary(reading: Reading? = null, stats: PanelStats = PanelStats.EMPTY) =
        panelSummary("host", paused = false, fault = null, reading, stats, windowMs = 5_000, EnStrings)
}
