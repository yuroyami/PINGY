package com.yuroyami.pingy.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.i18n.ArStrings
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.probe.ProbeFault
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeStatus
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Deck
import com.yuroyami.pingy.state.ReadResult
import com.yuroyami.pingy.ui.about.AboutScreen
import com.yuroyami.pingy.ui.about.DocumentScreen
import com.yuroyami.pingy.ui.about.LegalScreen
import com.yuroyami.pingy.ui.cockpit.CockpitScreen
import com.yuroyami.pingy.ui.harness.Baseline
import com.yuroyami.pingy.ui.harness.FAST_HOST
import com.yuroyami.pingy.ui.harness.Near
import com.yuroyami.pingy.ui.harness.PixelImage
import com.yuroyami.pingy.ui.harness.SLOW_HOST
import com.yuroyami.pingy.ui.harness.SceneRun
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.StillCockpit
import com.yuroyami.pingy.ui.harness.TwoPanels
import com.yuroyami.pingy.ui.harness.graphOf
import com.yuroyami.pingy.ui.harness.press
import com.yuroyami.pingy.ui.harness.requireSame
import kotlin.test.Test
import kotlin.test.assertTrue

/** The ridge painter rounds the edge of a curve differently from the pictures that were recorded first. */
private const val RIDGE_TOLERANCE = 2

/**
 * Whole screens, drawn twice and compared with the baseline of this machine.
 *
 * Two draws must agree to the last bit, or a comparison with the baseline means nothing.
 */
class ScreenPixelsTest {

    @Test
    fun stack() = check("main-stack", TwoPanels)

    @Test
    fun stack_in_arabic() = check(
        "main-stack-arabic", TwoPanels, SceneSize(360, 780, direction = LayoutDirection.Rtl), ArStrings,
    )

    @Test
    fun stack_with_large_text() = check("main-stack-large-text", TwoPanels, SceneSize(360, 780, fontScale = 2f))

    @Test
    fun grid() = check("main-grid", TwoPanels.copy(layout = PanelLayout.GRID), SceneSize(720, 640, density = 1f))

    @Test
    fun pages() = check("main-pages", TwoPanels.copy(layout = PanelLayout.PAGER))

    @Test
    fun settings_deck() = check("main-settings", TwoPanels) { panels[0].session.switchDeck(Deck.SETTINGS) }

    @Test
    fun settings_deck_with_reduced_motion() =
        check("main-settings-reduced-motion", TwoPanels.copy(reduceMotion = true)) {
            panels[0].session.switchDeck(Deck.SETTINGS)
        }

    @Test
    fun samples_deck() = check("main-samples", TwoPanels) { panels[0].session.switchDeck(Deck.SAMPLES) }

    @Test
    fun fault_and_undo() = check("main-fault", TwoPanels) {
        probe(FAST_HOST).status.value =
            ProbeStatus(ProbePhase.PROBING, fault = ProbeFault(LocalFault.RESOLVE_FAILED))
        cockpit.notices.postUndo({ "9.9.9.9 removed" }) {}
    }

    /** The app stopped every probe at the end of the history, for example because it left the screen. */
    @Test
    fun folded_and_paused() = check("main-paused", TwoPanels) {
        listOf(FAST_HOST, SLOW_HOST).forEach { probe(it).setActive(false) }
        panels[0].session.toggleDeck()
    }

    @Test
    fun preset_menu() = check("main-presets", TwoPanels, act = { scene.press(EnStrings.presetTargets) })

    // The next three stop half way, so they also hold the timing of the animations.

    @Test
    fun preset_menu_half_open() =
        check("main-presets-opening", TwoPanels, act = { scene.press(EnStrings.presetTargets) }, atMs = 416)

    @Test
    fun deck_half_changed() = check("main-deck-changing", TwoPanels, act = { scene.press(EnStrings.panelSettings) }, atMs = 480)

    @Test
    fun reading_half_way_to_its_colour() = check("main-reading-fading", TwoPanels, atMs = 80) {
        cockpit.notices.post { "9.9.9.9 removed" }
    }

    @Test
    fun help_under_the_statistics() = check("main-help", TwoPanels, act = { scene.press(EnStrings.whatDoTheseMean) })

    @Test
    fun a_finger_reads_the_graph() = check("main-scrub", TwoPanels, act = {
        val graph = scene.graphOf(FAST_HOST).boundsInRoot
        touch(PointerEventType.Press, graph.center.x, graph.center.y)
    })

    @Test
    fun first_run() = check("main-first-run", ReadResult.Empty) { Main(it) }

    @Test
    fun emptied() = check("main-empty", CockpitSettings())

    @Test
    fun loading() = check("main-loading", saved = null) { Main(it) }

    @Test
    fun failed_load() = check("main-load-failed", ReadResult.Failed("broken")) { Main(it) }

    @Test
    fun about() = checkScreen("about") { AboutScreen(false, {}, {}, {}) }

    @Test
    fun legal() = checkScreen("legal") { LegalScreen({}, {}) }

    @Test
    fun document() = checkScreen("document") {
        DocumentScreen(Screen.Document("files/legal/PRIVACY_POLICY.md", EnStrings.privacyPolicy)) {}
    }

    // ---- fixture

    @Composable
    private fun Main(cockpit: Cockpit) = CockpitScreen(cockpit, onOpenAbout = {})

    private fun checkScreen(name: String, content: @Composable () -> Unit) =
        check(name, ReadResult.Loaded(CockpitSettings(), 0)) { content() }

    private fun check(
        name: String,
        settings: CockpitSettings,
        size: SceneSize = SceneSize(360, 780),
        strings: Strings = EnStrings,
        act: (SceneRun.() -> Unit)? = null,
        atMs: Long = 960,
        setUp: StillCockpit.() -> Unit = {},
    ) = check(name, ReadResult.Loaded(settings, 0), size, strings, act, atMs, setUp) { Main(it) }

    private fun check(
        name: String,
        saved: ReadResult?,
        size: SceneSize = SceneSize(360, 780),
        strings: Strings = EnStrings,
        act: (SceneRun.() -> Unit)? = null,
        atMs: Long = 960,
        setUp: StillCockpit.() -> Unit = {},
        content: @Composable (Cockpit) -> Unit,
    ) {
        fun draw() = draw(saved, size, strings, act, atMs, setUp, content)
        val (first, ridge) = draw()
        assertTrue(first.colorCount() > 20, "$name is almost blank: ${first.colorCount()} colours")
        requireSame("$name-twice", first, draw().first)
        Baseline.OfThisMachine.check(name, first, ridge)
    }

    /** The picture at [atMs], and where its ridge graph is. */
    private fun draw(
        saved: ReadResult?,
        size: SceneSize,
        strings: Strings,
        act: (SceneRun.() -> Unit)?,
        atMs: Long,
        setUp: StillCockpit.() -> Unit,
        content: @Composable (Cockpit) -> Unit,
    ): Pair<PixelImage, Near?> = StillCockpit(saved).use { still ->
        val hasPanels = still.panels.isNotEmpty()
        if (hasPanels) still.fillTwo()
        still.setUp()
        still.open(size, strings, content).use { run ->
            if (act != null) {
                run.play(ACT_AT_MS)
                run.act()
            }
            val picture = run.play(atMs - run.atMs + 1)
            val ridge = if (hasPanels) Near(run.scene.graphOf(FAST_HOST).boundsInRoot, RIDGE_TOLERANCE) else null
            picture to ridge
        }
    }
}

private const val ACT_AT_MS = 320L
