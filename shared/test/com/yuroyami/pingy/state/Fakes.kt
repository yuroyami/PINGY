@file:OptIn(ExperimentalCoroutinesApi::class)

package com.yuroyami.pingy.state

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.yuroyami.pingy.i18n.EnStrings
import com.yuroyami.pingy.probe.CoreClock
import com.yuroyami.pingy.probe.PingHistory
import com.yuroyami.pingy.probe.ProbeHandle
import com.yuroyami.pingy.probe.ProbePhase
import com.yuroyami.pingy.probe.ProbeRunner
import com.yuroyami.pingy.probe.ProbeSettings
import com.yuroyami.pingy.probe.ProbeStatus
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path

internal class FakeProbe(
    override val host: String,
    var settings: ProbeSettings,
    active: Boolean,
) : ProbeHandle {
    var active = active
        private set
    var removed = false

    override val history: PingHistory get() = error("no test of the state package reads the history")
    override val status = MutableStateFlow(ProbeStatus(ProbePhase.PAUSED))

    override fun update(settings: ProbeSettings) {
        this.settings = settings
    }

    override fun setActive(active: Boolean) {
        this.active = active
    }

    override fun remove(): Job {
        removed = true
        return Job().apply { complete() }
    }
}

/** Starts in the foreground, so a cockpit that does not say otherwise is caught. */
internal class FakeRunner : ProbeRunner {
    override val clock = CoreClock { 0L }
    val probes = mutableListOf<FakeProbe>()
    var foreground = true
    val foregroundCalls = mutableListOf<Boolean>()

    /** What [setForeground] returns. A test can leave it open, like a socket that does not close. */
    var socketsClosed: Job = Job().apply { complete() }

    /** The hosts that get packets now. */
    val sending get() = probes.filter { foreground && it.active && !it.removed }.map { it.host }

    override fun add(host: String, settings: ProbeSettings, active: Boolean) =
        FakeProbe(host, settings, active).also { probes += it }

    override fun setForeground(foreground: Boolean): Job {
        this.foreground = foreground
        foregroundCalls += foreground
        return socketsClosed
    }

    var networkChanges = 0
        private set

    override fun networkChanged() {
        networkChanges++
    }
}

/** A store in memory. A write is what the next [read] returns. */
internal class FakeStore(var file: ReadResult = ReadResult.Empty) : SettingsStore {
    val writes = mutableListOf<CockpitSettings>()
    var reads = 0
    var tries = 0
    var copies = 0

    /** [read] waits for this. */
    var gate = CompletableDeferred(Unit)

    /** This many writes fail before one works. */
    var failingWrites = 0
    var copyWorks = true
    var setAsideResult: SetAsideResult = SetAsideResult.Kept("old.bak")

    override suspend fun read(): ReadResult {
        reads++
        gate.await()
        return file
    }

    override suspend fun write(settings: CockpitSettings): Boolean {
        tries++
        if (failingWrites > 0) {
            failingWrites--
            return false
        }
        writes += settings
        file = ReadResult.Loaded(settings, skipped = 0)
        return true
    }

    override suspend fun setAside() = setAsideResult

    override suspend fun keepCopy(): Boolean {
        if (copyWorks) copies++
        return copyWorks
    }
}

/** A main thread that a test can block, as `runBlocking` does when the desktop app quits. */
internal class BlockableMain : CoroutineDispatcher() {
    private val held = ArrayDeque<Runnable>()
    private var blocked = false

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (blocked) held += block else block.run()
    }

    fun block() {
        blocked = true
    }

    fun unblock() {
        blocked = false
        while (held.isNotEmpty()) held.removeFirst().run()
    }
}

/** One launch of the app. Everything runs on the virtual clock of the test. */
internal class Launch(val cockpit: Cockpit, val runner: FakeRunner) {
    val hosts get() = cockpit.settings.value.panels.map { it.host }
    val notice get() = cockpit.notices.current.value
    val noticeText get() = notice?.text?.invoke(EnStrings)

    fun panel(host: String) = cockpit.settings.value.panels.first { it.host == host }

    fun tapNotice() {
        val shown = checkNotNull(notice)
        checkNotNull(shown.action).run()
        cockpit.notices.dismiss(shown.id)
    }
}

internal class CockpitScope(val test: TestScope) {
    val dispatcher = StandardTestDispatcher(test.testScheduler)
    val process = CoroutineScope(dispatcher + Job())

    fun settle() = test.advanceUntilIdle()

    /** Starts the app and brings it to the foreground, as every shell does. */
    fun launchApp(
        store: SettingsStore,
        main: CoroutineScope = process,
        networkChanges: Flow<Unit> = emptyFlow(),
    ): Launch {
        val runner = FakeRunner()
        val app = Launch(Cockpit(store, runner, networkChanges, main, background = process), runner)
        app.cockpit.enterForeground()
        return app
    }
}

internal fun cockpitTest(body: suspend CockpitScope.() -> Unit): TestResult = runTest {
    val scope = CockpitScope(this)
    try {
        scope.body()
    } finally {
        scope.process.cancel()
    }
}

internal fun saved(vararg hosts: String, skipped: Int = 0) =
    ReadResult.Loaded(CockpitSettings(panels = hosts.map { PanelSettings(it) }), skipped)

/** Real files in a folder of their own. */
internal class StoreFolder(val path: Path) {
    val file = path / STORE_FILE_NAME

    val names get() = files.list(path).map { it.name }.sorted()

    fun bytes(name: String = STORE_FILE_NAME) = files.read(path / name) { readByteString() }

    fun writeText(text: String) = files.write(file) { writeUtf8(text) }

    /** Writes a real preferences file, the way an installed version of the app left it. */
    suspend fun writePreferences(dispatcher: CoroutineDispatcher, vararg pairs: Preferences.Pair<*>) {
        val job = Job()
        PreferenceDataStoreFactory.createWithPath(scope = CoroutineScope(dispatcher + job)) { file }
            .edit { it.putAll(*pairs) }
        job.cancelAndJoin()
    }

    companion object {
        val files = FileSystem.SYSTEM
    }
}

internal suspend fun withStoreFolder(body: suspend (StoreFolder) -> Unit) {
    val path = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "pingy-test-${Random.nextLong().toULong()}"
    StoreFolder.files.createDirectories(path)
    try {
        body(StoreFolder(path))
    } finally {
        StoreFolder.files.deleteRecursively(path)
    }
}
