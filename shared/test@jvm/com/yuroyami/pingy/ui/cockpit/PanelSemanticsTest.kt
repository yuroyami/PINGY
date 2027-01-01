package com.yuroyami.pingy.ui.cockpit

import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.probe.ProbeFault
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeStatus
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.ui.about.AboutScreen
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.findNode
import com.yuroyami.pingy.ui.harness.graphOf
import com.yuroyami.pingy.ui.harness.live
import com.yuroyami.pingy.ui.harness.press
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a screen reader hears for a panel, and what it can do with it. */
class PanelSemanticsTest {

    @Test
    fun the_graph_says_its_host_the_reading_and_the_statistics() = withPanels { run ->
        probe(FAST_HOST).reply(nowUs, rttMs = 41.0)
        live(run, 800)
        val spoken = spokenBy(run)
        assertTrue(spoken.startsWith("$FAST_HOST. "), spoken)
        assertContains(spoken, EnStrings.a11yLatestRtt(41))
        assertContains(spoken, EnStrings.a11yOverLastSeconds(5))
    }

    @Test
    fun a_panel_opened_while_paused_reports_the_samples_on_its_graph() = StillCockpit(TwoPanels).use { still ->
        val probe = still.probe(FAST_HOST)
        probe.reply(still.nowUs - 200_000, rttMs = 20.0)
        probe.reply(still.nowUs - 100_000, rttMs = 40.0)
        probe.setActive(false)

        still.open().use { run ->
            still.live(run, 480)
            val spoken = spokenBy(run)
            assertContains(spoken, EnStrings.a11ySentLost(2, 0))
            assertContains(spoken, EnStrings.a11yAverage(30))
        }
    }

    @Test
    fun a_panel_opened_while_paused_without_samples_reports_no_probes() = StillCockpit(TwoPanels).use { still ->
        still.probe(FAST_HOST).setActive(false)
        still.open().use { run ->
            still.live(run, 480)
            assertContains(spokenBy(run), EnStrings.a11yNoProbesSent)
        }
    }

    @Test
    fun it_says_that_it_is_paused() = withPanels { run ->
        cockpit.setPaused(FAST_HOST, true)
        live(run, 160)
        assertContains(spokenBy(run), EnStrings.paused)
    }

    @Test
    fun it_says_what_is_wrong_on_this_device() = withPanels { run ->
        probe(FAST_HOST).status.value =
            ProbeStatus(ProbePhase.RETRYING, fault = ProbeFault(LocalFault.RESOLVE_FAILED))
        live(run, 160)
        assertContains(spokenBy(run), EnStrings.faultResolveFailed)
    }

    @Test
    fun the_tap_has_an_action_with_a_state() = withPanels { run ->
        val session = panels[0].session
        assertNull(graph(run).getOrNull(SemanticsActions.Expand), "an open deck cannot be opened")
        graph(run).perform(SemanticsActions.Collapse)
        assertEquals(Deck.CLOSED, session.deck.value)

        live(run, 32)
        assertNull(graph(run).getOrNull(SemanticsActions.Collapse), "a closed deck cannot be closed")
        graph(run).perform(SemanticsActions.Expand)
        assertEquals(Deck.STATISTICS, session.deck.value)
    }

    @Test
    fun a_long_press_changes_no_setting() = withPanels { run ->
        assertNull(graph(run).getOrNull(SemanticsActions.OnLongClick))
        cockpit.edit(FAST_HOST) { it.copy(roof = 300) }
        live(run, 32)
        val graph = run.scene.graphOf(FAST_HOST).boundsInRoot
        run.touch(PointerEventType.Press, graph.center.x, graph.center.y)
        live(run, 800)
        run.touch(PointerEventType.Release, graph.center.x, graph.center.y)
        live(run, 32)
        assertEquals(300, panels[0].settings.roof)
    }

    @Test
    fun the_drag_over_the_graph_has_the_list_of_samples_instead() = withPanels { run ->
        custom(run, EnStrings.inspectSamples)
        assertEquals(Deck.SAMPLES, panels[0].session.deck.value)
        live(run, 32)
        custom(run, EnStrings.inspectSamples)
        assertEquals(Deck.SAMPLES, panels[0].session.deck.value, "the same action must not close the list")
    }

    @Test
    fun pause_and_resume_need_no_open_deck() = withPanels { run ->
        custom(run, EnStrings.pauseTarget(FAST_HOST))
        assertTrue(panels[0].settings.paused)
        live(run, 32)
        custom(run, EnStrings.resumeTarget(FAST_HOST))
        assertEquals(false, panels[0].settings.paused)
    }

    @Test
    fun every_button_on_the_graph_has_a_name() = withPanels { run ->
        val names = listOf(
            EnStrings.switchPanelStyle, EnStrings.inspectSamples, EnStrings.panelSettings,
            EnStrings.removeTarget(FAST_HOST),
        )
        names.forEach { assertNotNull(button(run, it), "no button is called $it") }
    }

    @Test
    fun the_button_of_the_open_deck_is_selected() = withPanels { run ->
        assertEquals(false, button(run, EnStrings.panelSettings)?.getOrNull(SemanticsProperties.Selected))
        run.scene.press(EnStrings.panelSettings)
        live(run, 32)
        assertEquals(true, button(run, EnStrings.panelSettings)?.getOrNull(SemanticsProperties.Selected))
        assertEquals(false, button(run, EnStrings.inspectSamples)?.getOrNull(SemanticsProperties.Selected))
    }

    @Test
    fun the_switch_in_about_has_a_name() = StillCockpit(CockpitSettings()).use { still ->
        still.open { AboutScreen(false, {}, {}, {}) }.use { run ->
            run.play(32)
            val switch = assertNotNull(run.scene.findNode { SemanticsProperties.ToggleableState in it.config })
            val name = switch.config.getOrNull(SemanticsProperties.ContentDescription)
            assertEquals(listOf(EnStrings.reduceMotionSetting), name)
        }
    }

    // ---- fixture

    private fun withPanels(test: StillCockpit.(SceneRun) -> Unit) = StillCockpit(TwoPanels).use { still ->
        still.fillTwo()
        still.open().use { run ->
            still.live(run, 480)
            still.test(run)
        }
    }

    private fun graph(run: SceneRun): SemanticsConfiguration = run.scene.graphOf(FAST_HOST).config

    private fun spokenBy(run: SceneRun): String = graph(run)[SemanticsProperties.ContentDescription].single()

    /** The first button called [name]. The panel of [FAST_HOST] is the first one. */
    private fun button(run: SceneRun, name: String): SemanticsConfiguration? = run.scene.findNode { node ->
        SemanticsActions.OnClick in node.config && node.children.any {
            it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(name)
        }
    }?.config

    private fun SemanticsConfiguration.perform(key: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>) {
        assertTrue(assertNotNull(getOrNull(key), "no action ${key.name}").action!!.invoke())
    }

    private fun custom(run: SceneRun, label: String) {
        val actions = graph(run).getOrNull(SemanticsActions.CustomActions).orEmpty()
        val names = actions.map { it.label }
        val action = assertNotNull(actions.find { it.label == label }, "no action $label in $names")
        assertTrue(action.action())
    }
}
