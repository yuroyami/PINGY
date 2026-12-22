package com.yuroyami.pingy.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.LayoutDirection
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.InertEngine
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.PingyViewmodel
import com.yuroyami.pingy.i18n.ArStrings
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.i18n.LocalStrings
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.logic.LocalFault
import com.yuroyami.pingy.logic.PanelSpec
import com.yuroyami.pingy.logic.Ping
import com.yuroyami.pingy.logic.PingPanel
import com.yuroyami.pingy.logic.StoreApi
import com.yuroyami.pingy.logic.StoreLoad
import com.yuroyami.pingy.ui.adam.LocalViewmodel
import com.yuroyami.pingy.ui.harness.Baseline
import com.yuroyami.pingy.ui.harness.PixelImage
import com.yuroyami.pingy.ui.harness.SceneSize
import com.yuroyami.pingy.ui.harness.press
import com.yuroyami.pingy.ui.harness.renderScene
import com.yuroyami.pingy.ui.harness.requireSame
import com.yuroyami.pingy.ui.main.components.LocalGraphNow
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Whole screens, drawn twice and compared with the baseline of this machine.
 *
 * Two draws must agree to the last bit, or a comparison with the baseline means nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenPixelsTest {

    /** The end of every recorded history, so ages never depend on the wall clock. */
    private val end = TimeSource.Monotonic.markNow()

    @AfterTest
    fun restoreDispatcher() = Dispatchers.resetMain()

    @Test
    fun stack() = check("main-stack") { twoPanels() }

    @Test
    fun stack_in_arabic() = check(
        "main-stack-arabic", SceneSize(360, 780, direction = LayoutDirection.Rtl), ArStrings,
    ) { twoPanels() }

    @Test
    fun stack_with_large_text() = check("main-stack-large-text", SceneSize(360, 780, fontScale = 2f)) { twoPanels() }

    @Test
    fun grid() = check("main-grid", SceneSize(720, 640, density = 1f)) {
        twoPanels()
        panelLayout.value = PanelLayout.GRID
    }

    @Test
    fun pages() = check("main-pages") {
        twoPanels()
        panelLayout.value = PanelLayout.PAGER
    }

    @Test
    fun settings_deck() = check("main-settings") {
        twoPanels()
        panels[0].showSettings.value = true
    }

    @Test
    fun settings_deck_with_reduced_motion() = check("main-settings-reduced-motion") {
        twoPanels()
        panels[0].showSettings.value = true
        reduceMotionOverride.value = true
    }

    @Test
    fun samples_deck() = check("main-samples") {
        twoPanels()
        panels[0].showSamples.value = true
    }

    @Test
    fun fault_and_undo() = check("main-fault") {
        twoPanels()
        panels[0].fault.value = LocalFault.RESOLVE_FAILED
        notify("9.9.9.9 removed", actionLabel = EnStrings.undo) {}
    }

    @Test
    fun folded_and_paused() = check("main-paused", running = false) {
        twoPanels()
        panels[0].expanded.value = false
    }

    @Test
    fun preset_menu() = check("main-presets", press = EnStrings.presetTargets) { twoPanels() }

    // The next three stop half way, so they also hold the timing of the animations.

    @Test
    fun preset_menu_half_open() = check("main-presets-opening", press = EnStrings.presetTargets, atMs = 416) { twoPanels() }

    @Test
    fun deck_half_changed() = check("main-deck-changing", press = EnStrings.panelSettings, atMs = 480) { twoPanels() }

    @Test
    fun reading_half_way_to_its_colour() = check("main-reading-fading", atMs = 80) {
        twoPanels()
        notify("9.9.9.9 removed")
    }

    @Test
    fun help_under_the_statistics() = check("main-help", press = EnStrings.whatDoTheseMean) { twoPanels() }

    @Test
    fun first_run() = check("main-first-run", load = StoreLoad.NotInitialized) {}

    @Test
    fun emptied() = check("main-empty") {}

    @Test
    fun loading() = check("main-loading", load = null) {}

    @Test
    fun failed_load() = check("main-load-failed", load = StoreLoad.Failed("broken")) {}

    @Test
    fun about() = check("about", screen = Screen.About) {}

    @Test
    fun legal() = check("legal", screen = Screen.Legal) {}

    @Test
    fun document() = check(
        "document", screen = Screen.Document("files/legal/PRIVACY_POLICY.md", EnStrings.privacyPolicy),
    ) {}

    // ---- fixture

    private fun check(
        name: String,
        size: SceneSize = SceneSize(360, 780),
        strings: Strings = EnStrings,
        screen: Screen = Screen.Main,
        load: StoreLoad? = StoreLoad.Loaded(emptyList(), null, null, 0),
        running: Boolean = true,
        press: String? = null,
        atMs: Long = 960,
        setUp: PingyViewmodel.() -> Unit,
    ) {
        fun draw() = draw(size, strings, screen, load, running, press, atMs, setUp)
        val first = draw()
        assertTrue(first.colorCount() > 20, "$name is almost blank: ${first.colorCount()} colours")
        requireSame("$name-twice", first, draw())
        Baseline.check(name, first)
    }

    private fun draw(
        size: SceneSize,
        strings: Strings,
        screen: Screen,
        load: StoreLoad?,
        running: Boolean,
        press: String?,
        atMs: Long,
        setUp: PingyViewmodel.() -> Unit,
    ): PixelImage {
        val scheduler = TestCoroutineScheduler()
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        val vm = PingyViewmodel(StillStore(load)) { _, _, _ -> InertEngine() }
        try {
            vm.strings = strings
            if (!running) runBlocking { vm.pauseMonitoring() }
            vm.setUp()
            // A panel starts on another thread, so wait until it says that it runs.
            if (running) vm.panels.forEach(::awaitRunning)
            return renderScene(
                size = size,
                lastFrameMs = atMs,
                scheduler = scheduler,
                onFrame = { scene: ImageComposeScene, at: Long -> if (at == 320L && press != null) scene.press(press) },
            ) {
                ScreenFrame(vm, strings) { screen.UI() }
            }
        } finally {
            vm.panels.toList().forEach { vm.removePanel(it) }
        }
    }

    /** What `AdamScreenUI` puts around a screen, without navigation. */
    @Composable
    private fun ScreenFrame(vm: PingyViewmodel, strings: Strings, content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalViewmodel provides vm,
            LocalStrings provides strings,
            LocalGraphNow provides { end },
        ) {
            PingyTheme(reduceMotion = reduceMotion()) { content() }
        }
    }

    private fun PingyViewmodel.twoPanels() {
        addPanel("1.1.1.1")
        addPanel("connectivitycheck.gstatic.com")
        fill(panels[0], seed = 1, typicalMs = 24.0, everyMs = 40)
        fill(panels[1], seed = 2, typicalMs = 210.0, everyMs = 220)
        panels[1].styleOverride.value = GraphStyle.PINGLETTES
    }

    /** Eight seconds of replies with a few timeouts, and one probe still in the air. */
    private fun fill(panel: PingPanel, seed: Int, typicalMs: Double, everyMs: Int) {
        val random = Random(seed)
        for (age in 8_000 downTo everyMs step everyMs) {
            val at = end - age.milliseconds
            val lost = age > 3_000 && random.nextInt(12) == 0
            panel.pings.add(
                if (lost) Ping.timeout(at) else Ping.reply(typicalMs * (0.7 + random.nextDouble()), at),
            )
        }
        panel.pings.add(Ping.pending(end - (everyMs / 2).milliseconds))
    }

    private fun awaitRunning(panel: PingPanel) {
        val deadline = TimeSource.Monotonic.markNow() + 10_000.milliseconds
        while (!panel.running.value) {
            assertTrue(deadline.hasNotPassedNow(), "${panel.ip} did not start")
            Thread.sleep(2)
        }
    }
}

/** A store that answers with [load], or never answers when it is null. */
private class StillStore(private val load: StoreLoad?) : StoreApi {
    override suspend fun load(): StoreLoad = load ?: CompletableDeferred<StoreLoad>().await()

    override suspend fun save(
        panels: List<PanelSpec>,
        graphStyle: String,
        panelLayout: String,
        reduceMotion: Boolean,
    ): Boolean = true

    override suspend fun quarantine(): String? = null
}
