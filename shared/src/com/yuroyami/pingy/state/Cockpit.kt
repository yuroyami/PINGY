package com.yuroyami.pingy.state

import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.logic.canonicalTargetKey
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.probe.ProbeHandle
import com.yuroyami.pingy.probe.ProbeRunner
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Where the cockpit is with its saved settings. */
sealed interface LoadState {
    data object Loading : LoadState

    /** Nothing was ever saved. Nothing probes until the user adds a target. */
    data object FirstRun : LoadState

    data object Ready : LoadState

    /** The saved file could not be read. It stays as it is, and nothing is saved. */
    data class Failed(val message: String) : LoadState
}

enum class AddResult { Added, Duplicate, AtCapacity }

/** What the deck below a graph shows. */
enum class Deck { CLOSED, STATISTICS, SETTINGS, SAMPLES }

/** The part of a panel that is not saved: its probe and what its deck shows. Use the deck on the main thread. */
class PanelSession internal constructor(val probe: ProbeHandle) {
    val host: String get() = probe.host

    val deck: StateFlow<Deck>
        field = MutableStateFlow(Deck.STATISTICS)

    private var reopensWith = Deck.STATISTICS

    /** Closes the deck, or opens it again with what it showed before. */
    fun toggleDeck() {
        if (deck.value == Deck.CLOSED) {
            deck.value = reopensWith
        } else {
            reopensWith = deck.value
            deck.value = Deck.CLOSED
        }
    }

    /** Shows [content]. When the deck shows that already, the statistics come back. */
    fun switchDeck(content: Deck) {
        deck.value = if (deck.value == content) Deck.STATISTICS else content
    }
}

/** One panel on screen. */
data class Panel(val settings: PanelSettings, val session: PanelSession)

/**
 * The state of the whole app: the settings, the panels and their probes.
 *
 * The process has one, and it outlives every window and activity. Call it on the main thread,
 * except [flush].
 *
 * @param networkChanges emits when the device moved to another network. It is collected only in the foreground.
 * @param main runs on the main thread.
 * @param background must not need the main thread. Both scopes live as long as the process.
 */
class Cockpit(
    private val store: SettingsStore,
    private val runner: ProbeRunner,
    private val networkChanges: Flow<Unit>,
    private val main: CoroutineScope,
    private val background: CoroutineScope,
) {
    val load: StateFlow<LoadState>
        field = MutableStateFlow<LoadState>(LoadState.Loading)

    /** The only copy of what the user chose. [panels] follows it. */
    val settings: StateFlow<CockpitSettings>
        field = MutableStateFlow(CockpitSettings())

    val panels: StateFlow<List<Panel>>
        field = MutableStateFlow<List<Panel>>(emptyList())

    val notices = Notices()

    val clock: CoreClock get() = runner.clock

    /** Null until the saved file was read, because a write before that would erase it. */
    @Volatile
    private var writer: SettingsWriter? = null

    /** The read or the fresh start that runs now. */
    private var storeWork: Job? = null

    /** Runs in the foreground only. */
    private var networkWatch: Job? = null

    /** The notice about a failed save, as long as it is true. */
    private var saveFailedNotice: Long? = null

    init {
        // The shell reports the foreground. A start in the background sends nothing.
        runner.setForeground(false)
        storeWork = main.launch { readStore() }
    }

    /** Adds a target that `parseTarget` accepted. */
    fun add(host: String): AddResult = insert(PanelSettings(host), settings.value.panels.size)

    /** Removes a target and offers Undo. */
    fun remove(host: String) {
        val index = settings.value.panels.indexOfFirst { it.host == host }
        if (index < 0) return
        val removed = settings.value.panels[index]
        change { it.copy(panels = it.panels - removed) }
        notices.postUndo({ it.panelRemoved(host) }) { putBack(removed, index) }
    }

    /** Changes the settings of one target. The host itself cannot change. */
    fun edit(host: String, edit: (PanelSettings) -> PanelSettings) = change { all ->
        all.copy(panels = all.panels.map { if (it.host == host) edit(it).copy(host = host).inRange() else it })
    }

    fun setPaused(host: String, paused: Boolean) = edit(host) { it.copy(paused = paused) }

    /** Puts the sliders of one target back to their defaults and offers Undo. */
    fun resetTuning(host: String) {
        val before = settings.value.panels.find { it.host == host } ?: return
        edit(host) { it.withTuningOf(PanelSettings(host)) }
        notices.postUndo({ it.settingsWereReset }) { edit(host) { it.withTuningOf(before) } }
    }

    /** Panels with their own style keep it. [clearOwnStyles] drops those. */
    fun setGraphStyle(style: GraphStyle) = change { it.copy(graphStyle = style) }

    fun clearOwnStyles() = change { all -> all.copy(panels = all.panels.map { it.copy(style = null) }) }

    fun setLayout(layout: PanelLayout) = change { it.copy(layout = layout) }

    fun setReduceMotion(on: Boolean) = change { it.copy(reduceMotion = on) }

    /** Reads the saved file again after a failed read. Panels added since then stay. */
    fun retryLoad() = workOnFailedStore { readStore() }

    /** Keeps the unreadable file under another name and saves to a new one from here on. */
    fun startFresh() = workOnFailedStore {
        when (val result = store.setAside()) {
            is SetAsideResult.Kept -> notices.post { it.storeQuarantined(result.fileName) }
            SetAsideResult.NoFile -> Unit
            SetAsideResult.Failed -> {
                notices.post { it.storeUnreadable }
                return@workOnFailedStore
            }
        }
        startEmpty()
    }

    /** Every probe starts afresh on the network of this moment, so a move in the background needs no report. */
    fun enterForeground() {
        if (networkWatch == null) {
            networkWatch = background.launch { networkChanges.collect { runner.networkChanged() } }
        }
        runner.setForeground(true)
    }

    /** Stops every probe and saves. [onReleased] runs when the sockets are closed and the save has ended. */
    fun leaveForeground(onReleased: () -> Unit = {}) {
        networkWatch?.cancel()
        networkWatch = null
        val released = runner.setForeground(false)
        main.launch {
            flush()
            released.join()
            onReleased()
        }
    }

    /**
     * Saves now. Returns true when the newest settings are on the disk.
     *
     * It is safe from any thread and does not need the main thread.
     */
    suspend fun flush(): Boolean = writer?.flush() ?: false

    private fun workOnFailedStore(work: suspend () -> Unit) {
        if (load.value !is LoadState.Failed || storeWork?.isActive == true) return
        storeWork = main.launch { work() }
    }

    private suspend fun readStore() {
        when (val result = store.read()) {
            ReadResult.Empty -> startEmpty()
            is ReadResult.Loaded -> startWith(result)
            is ReadResult.Failed -> {
                load.value = LoadState.Failed(result.message)
                notices.post { it.storeUnreadable }
            }
        }
    }

    private fun startEmpty() {
        startWriter(onDisk = null, copyFirst = false)
        val now = settings.value
        if (now != CockpitSettings()) writer?.offer(now)
        load.value = if (now.panels.isEmpty()) LoadState.FirstRun else LoadState.Ready
    }

    private fun startWith(saved: ReadResult.Loaded) {
        val together = (settings.value.panels + saved.settings.panels).distinctBy { canonicalTargetKey(it.host) }
        val fitting = together.take(Limits.MAX_PANELS)
        val skipped = saved.skipped + together.size - fitting.size
        // With skipped records, the file holds more than the app shows. Keep it, then save the rest.
        startWriter(onDisk = saved.settings.takeIf { skipped == 0 }, copyFirst = skipped > 0)
        show(saved.settings.copy(panels = fitting))
        load.value = LoadState.Ready
        if (skipped > 0) notices.post { it.skippedRecords(skipped) }
    }

    private fun startWriter(onDisk: CockpitSettings?, copyFirst: Boolean) {
        writer = SettingsWriter(store, background, onDisk, copyFirst) { failing ->
            main.launch { tellSaveFailed(failing) }
        }
    }

    private fun tellSaveFailed(failing: Boolean) {
        saveFailedNotice?.let(notices::withdraw)
        saveFailedNotice =
            if (failing) notices.postAction({ it.saveFailed }, { it.retry }) { writer?.retry() } else null
    }

    private fun insert(panel: PanelSettings, index: Int): AddResult {
        val now = settings.value.panels
        if (now.size >= Limits.MAX_PANELS) return AddResult.AtCapacity
        val key = canonicalTargetKey(panel.host)
        if (now.any { canonicalTargetKey(it.host) == key }) return AddResult.Duplicate
        val at = index.coerceAtMost(now.size)
        change { it.copy(panels = now.take(at) + panel + now.drop(at)) }
        if (load.value == LoadState.FirstRun) load.value = LoadState.Ready
        return AddResult.Added
    }

    private fun putBack(removed: PanelSettings, index: Int) {
        when (insert(removed, index)) {
            AddResult.Added -> Unit
            AddResult.Duplicate -> notices.post { it.targetAlreadyMonitored(removed.host) }
            AddResult.AtCapacity -> notices.post { it.panelLimitReached }
        }
    }

    private fun change(edit: (CockpitSettings) -> CockpitSettings) {
        val next = edit(settings.value)
        if (next != settings.value) show(next)
    }

    private fun show(next: CockpitSettings) {
        settings.value = next
        panels.value = follow(panels.value, next.panels)
        writer?.offer(next)
    }

    /** Opens, changes and removes probes until they match [wanted]. */
    private fun follow(now: List<Panel>, wanted: List<PanelSettings>): List<Panel> {
        val open = now.associateBy { it.settings.host }
        val next = wanted.map { settings ->
            val panel = open[settings.host] ?: return@map open(settings)
            val probe = panel.session.probe
            if (panel.settings.probe != settings.probe) probe.update(settings.probe)
            if (panel.settings.paused != settings.paused) probe.setActive(!settings.paused)
            panel.copy(settings = settings)
        }
        val kept = wanted.mapTo(HashSet()) { it.host }
        now.filter { it.settings.host !in kept }.forEach { it.session.probe.remove() }
        return next
    }

    private fun open(settings: PanelSettings): Panel =
        Panel(settings, PanelSession(runner.add(settings.host, settings.probe, active = !settings.paused)))
}
