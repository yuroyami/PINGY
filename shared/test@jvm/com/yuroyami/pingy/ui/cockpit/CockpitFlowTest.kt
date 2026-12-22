package com.yuroyami.pingy.ui.cockpit

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.i18n.ArStrings
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.probe.ProbeFault
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeStatus
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.findNode
import com.yuroyami.pingy.ui.harness.graphOf
import com.yuroyami.pingy.ui.harness.live
import com.yuroyami.pingy.ui.harness.press
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What happens on the screen after a user did something. */
class CockpitFlowTest {

    private val four = CockpitSettings(
        panels = listOf(FAST_HOST, "9.9.9.9", "8.8.8.8", "192.168.1.1").map(::PanelSettings),
    )
    private var keyboardHides = 0

    private val keyboard = object : SoftwareKeyboardController {
        override fun show() = Unit
        override fun hide() {
            keyboardHides++
        }
    }

    // ---- after Add

    @Test
    fun a_new_panel_comes_into_view_and_the_keyboard_goes_away() {
        for (layout in PanelLayout.entries) for (reduced in listOf(false, true)) {
            keyboardHides = 0
            withCockpit(four.copy(layout = layout, reduceMotion = reduced)) { run ->
                assertNull(visible(run, "new.example.com"))
                add(run, "new.example.com")
                live(run, 1_600)
                val graph = assertNotNull(visible(run, "new.example.com"), "$layout, reduced $reduced: out of view")
                assertTrue(graph.top < 780 * 2f, "$graph")
                assertEquals(1, keyboardHides)
            }
        }
    }

    @Test
    fun a_host_that_is_not_added_keeps_the_keyboard_and_the_place() = withCockpit(four) { run ->
        add(run, "9.9.9.9")
        live(run, 800)
        add(run, "not a host")
        live(run, 800)
        assertEquals(0, keyboardHides)
        assertNotNull(visible(run, FAST_HOST))
    }

    // ---- nothing jumps

    @Test
    fun no_message_moves_a_panel() {
        for (fontScale in listOf(1f, 2f)) withCockpit(four, SceneSize(360, 780, fontScale = fontScale)) { run ->
            val before = run.scene.graphOf(FAST_HOST).boundsInRoot
            fun check(what: String) {
                live(run, 480)
                assertEquals(before, run.scene.graphOf(FAST_HOST).boundsInRoot, "$what at font scale $fontScale")
            }
            cockpit.notices.post { "9.9.9.9 removed" }
            check("a notice")
            cockpit.notices.post { "a.very.long.host.name.that.needs.more.than.one.line.example.com is added ".repeat(3) }
            check("a long notice")
            cockpit.notices.postUndo({ "9.9.9.9 removed" }) {}
            check("a notice with a button")
            probe(FAST_HOST).status.value =
                ProbeStatus(ProbePhase.PROBING, fault = ProbeFault(LocalFault.RESOLVE_FAILED))
            check("a fault")
        }
    }

    @Test
    fun the_message_of_a_fault_is_no_part_of_the_graph_for_a_screen_reader() = withCockpit(four) { run ->
        probe(FAST_HOST).status.value =
            ProbeStatus(ProbePhase.PROBING, fault = ProbeFault(LocalFault.RESOLVE_FAILED))
        live(run, 160)
        // A live region on the graph would read its statistics aloud several times a second.
        assertNull(run.scene.graphOf(FAST_HOST).config.getOrNull(SemanticsProperties.LiveRegion))
        val message = assertNotNull(textNode(run, EnStrings.faultResolveFailed))
        assertNotNull(message.config.getOrNull(SemanticsProperties.LiveRegion))
    }

    // ---- where things are

    @Test
    fun in_arabic_the_buttons_stay_on_the_right_of_the_graph() = withCockpit(
        four, SceneSize(360, 780, direction = LayoutDirection.Rtl), ArStrings,
    ) { run ->
        val graph = run.scene.graphOf(FAST_HOST).boundsInRoot
        val remove = buttonBounds(run, ArStrings.removeTarget(FAST_HOST))
        val style = buttonBounds(run, ArStrings.switchPanelStyle)
        assertTrue(style.left > graph.center.x - 60f && remove.right <= graph.right, "$style $remove in $graph")
        assertTrue(style.left < remove.left, "the order of the buttons is mirrored")
    }

    @Test
    fun reset_and_pause_come_after_every_slider_and_do_not_share_a_line_when_they_do_not_fit() {
        val host = "connectivitycheck.gstatic.com"
        withCockpit(CockpitSettings(panels = listOf(PanelSettings(host)))) { run ->
            panels[0].session.switchDeck(Deck.SETTINGS)
            live(run, 960)
            val height = assertNotNull(textNode(run, EnStrings.settingHeight)).boundsInRoot
            val reset = assertNotNull(textNode(run, EnStrings.resetPanelSettings)).boundsInRoot
            val pause = assertNotNull(textNode(run, EnStrings.pauseTarget(host))).boundsInRoot
            assertTrue(height.bottom <= reset.top, "$height $reset")
            assertTrue(pause.top >= reset.bottom || pause.left >= reset.right, "$reset $pause")
        }
    }

    @Test
    fun the_statistics_are_whole_at_every_text_size() {
        for (fontScale in listOf(1f, 1.3f, 2f)) withCockpit(TwoPanels, SceneSize(360, 780, fontScale = fontScale)) { run ->
            fillTwo()
            live(run, 960)
            val line = assertNotNull(run.scene.findNode { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { EnStrings.statRange in it.text } == true
            })
            val layouts = mutableListOf<TextLayoutResult>()
            line.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertTrue(!layouts.single().hasVisualOverflow, "the line is cut at font scale $fontScale")
        }
    }

    // ---- the layout button

    @Test
    fun the_grid_is_skipped_when_it_would_have_one_column() {
        assertEquals(PanelLayout.GRID, PanelLayout.COLUMN.next(gridFits = true))
        assertEquals(PanelLayout.PAGER, PanelLayout.COLUMN.next(gridFits = false))
        for (fits in listOf(true, false)) {
            assertEquals(PanelLayout.PAGER, PanelLayout.GRID.next(fits))
            assertEquals(PanelLayout.COLUMN, PanelLayout.PAGER.next(fits))
        }
        fun afterOnePress(widthDp: Int): PanelLayout {
            var layout = PanelLayout.COLUMN
            withCockpit(four, SceneSize(widthDp, 780, density = 1f)) { run ->
                run.scene.press(EnStrings.cyclePanelLayout)
                live(run, 32)
                layout = cockpit.settings.value.layout
            }
            return layout
        }
        assertEquals(PanelLayout.PAGER, afterOnePress(widthDp = 639))
        assertEquals(PanelLayout.GRID, afterOnePress(widthDp = 640))
    }

    // ---- fixture

    private fun withCockpit(
        settings: CockpitSettings,
        size: SceneSize = SceneSize(360, 780),
        strings: Strings = EnStrings,
        test: StillCockpit.(SceneRun) -> Unit,
    ) = StillCockpit(settings).use { still ->
        still.open(size, strings) {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                CockpitScreen(it, onOpenAbout = {})
            }
        }.use { run ->
            still.live(run, 480)
            still.test(run)
        }
    }

    private fun StillCockpit.add(run: SceneRun, host: String) {
        val field = assertNotNull(run.scene.findNode { SemanticsActions.SetText in it.config })
        field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(host))
        live(run, 32)
        run.scene.press(EnStrings.addTarget)
    }

    /** The part of the graph of [host] that is on screen, or null when there is none. */
    private fun visible(run: SceneRun, host: String): Rect? = run.scene.findNode { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("$host. ") } == true
    }?.boundsInRoot?.takeIf { it.width > 100f && it.height > 100f }

    private fun textNode(run: SceneRun, text: String) = run.scene.findNode { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }

    private fun buttonBounds(run: SceneRun, name: String): Rect = assertNotNull(
        run.scene.findNode { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(name) }, name,
    ).boundsInRoot
}
