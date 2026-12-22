package com.yuroyami.pingy.ui.harness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.i18n.LocalStrings
import com.yuroyami.pingy.i18n.Strings
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.probe.Outcome
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.ProbeHandle
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeRunner
import com.yuroyami.pingy.probe.ProbeSettings
import com.yuroyami.pingy.probe.ProbeStatus
import com.yuroyami.pingy.state.Cockpit
import com.yuroyami.pingy.state.CockpitSettings
import com.yuroyami.pingy.state.Panel
import com.yuroyami.pingy.state.PanelSettings
import com.yuroyami.pingy.state.ReadResult
import com.yuroyami.pingy.state.SetAsideResult
import com.yuroyami.pingy.state.SettingsStore
import com.yuroyami.pingy.ui.cockpit.CockpitScreen
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.random.Random

/** The end of every recorded history. A whole second, because the time grid follows whole seconds. */
const val END_US = 86_400_000_000L

const val FAST_HOST = "1.1.1.1"
const val SLOW_HOST = "connectivitycheck.gstatic.com"

/** A ridge graph and a bar graph. [StillCockpit.fillTwo] gives them their samples. */
internal val TwoPanels = CockpitSettings(
    panels = listOf(PanelSettings(FAST_HOST), PanelSettings(SLOW_HOST, style = GraphStyle.PINGLETTES)),
)

/** A cockpit that sends nothing. Its clock and its histories change only when a test changes them. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class StillCockpit(
    saved: ReadResult? = ReadResult.Loaded(CockpitSettings(), skipped = 0),
    val scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
) : AutoCloseable {
    private val process = CoroutineScope(UnconfinedTestDispatcher(scheduler) + Job())
    private val runner = StillRunner()
    val cockpit = Cockpit(StillStore(saved), runner, emptyFlow(), main = process, background = process)

    constructor(settings: CockpitSettings) : this(ReadResult.Loaded(settings, skipped = 0))

    var nowUs: Long by runner::nowUs

    val panels: List<Panel> get() = cockpit.panels.value

    fun probe(host: String): StillProbe = panels.first { it.settings.host == host }.session.probe as StillProbe

    fun fillTwo() {
        probe(FAST_HOST).fill(seed = 1, typicalMs = 24.0, everyMs = 40)
        probe(SLOW_HOST).fill(seed = 2, typicalMs = 210.0, everyMs = 220)
    }

    /** A scene with [content], on the same virtual time as the cockpit. */
    fun open(
        size: SceneSize = SceneSize(360, 780),
        strings: Strings = EnStrings,
        content: @Composable (Cockpit) -> Unit = { CockpitScreen(it, onOpenAbout = {}) },
    ) = SceneRun(size, scheduler) {
        val settings by cockpit.settings.collectAsState()
        CompositionLocalProvider(LocalStrings provides strings) {
            PingyTheme(reduceMotion = settings.reduceMotion) { content(cockpit) }
        }
    }

    override fun close() = process.cancel()
}

/** Plays [ms] milliseconds of [run]. The clock of the samples goes on, and [onFrame] runs before each frame. */
internal fun StillCockpit.live(run: SceneRun, ms: Long, onFrame: () -> Unit = {}): PixelImage {
    var last: PixelImage? = null
    val untilMs = run.atMs + ms
    while (run.atMs < untilMs) {
        nowUs += run.frameMs * 1_000
        onFrame()
        last = run.frame()
    }
    return last ?: run.frame()
}

internal class StillRunner : ProbeRunner {
    var nowUs = END_US
    override val clock = CoreClock { nowUs }

    override fun add(host: String, settings: ProbeSettings, active: Boolean) =
        StillProbe(host, active, clock)

    override fun setForeground(foreground: Boolean): Job = done()
    override fun networkChanged() = Unit
}

internal class StillProbe(
    override val host: String,
    active: Boolean = true,
    private val clock: CoreClock = CoreClock { END_US },
) : ProbeHandle {
    override val history = PingHistory()
    override val status = MutableStateFlow(ProbeStatus(if (active) ProbePhase.PROBING else ProbePhase.PAUSED))

    override fun update(settings: ProbeSettings) = Unit
    override fun remove(): Job = done()

    /** Does what the probe loop does. A stop writes a last sample, and then the new phase. */
    override fun setActive(active: Boolean) {
        if (!active) history.append(clock.nowUs(), Outcome.UNOBSERVED)
        status.value = ProbeStatus(if (active) ProbePhase.PROBING else ProbePhase.PAUSED)
    }

    fun reply(atUs: Long, rttMs: Double) {
        history.append(atUs, Outcome.reply((rttMs * 1_000).toLong()))
    }

    /** Eight seconds of replies with a few timeouts, and one probe still in the air. They end at [END_US]. */
    fun fill(seed: Int, typicalMs: Double, everyMs: Int) {
        val random = Random(seed)
        for (ageMs in 8_000 downTo everyMs step everyMs) {
            val atUs = END_US - ageMs * 1_000L
            val lost = ageMs > 3_000 && random.nextInt(12) == 0
            if (lost) history.append(atUs, Outcome.TIMEOUT) else reply(atUs, typicalMs * (0.7 + random.nextDouble()))
        }
        history.append(END_US - everyMs * 1_000L / 2, Outcome.PENDING)
    }
}

/** Answers with [saved], or never when it is null. */
private class StillStore(private val saved: ReadResult?) : SettingsStore {
    override suspend fun read(): ReadResult = saved ?: awaitCancellation()
    override suspend fun write(settings: CockpitSettings) = true
    override suspend fun setAside(): SetAsideResult = SetAsideResult.NoFile
    override suspend fun keepCopy() = true
}

private fun done(): Job = Job().apply { complete() }
