package com.yuroyami.pingy.state

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.logic.canonicalTargetKey
import com.yuroyami.pingy.utils.loggye
import com.yuroyami.pingy.utils.pingyDataStoreDir
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath

/** File name of the saved settings on every platform. */
const val STORE_FILE_NAME: String = "pingy.preferences_pb"

sealed interface ReadResult {
    /** Nothing was ever saved. This is the first run. */
    data object Empty : ReadResult

    /** [skipped] counts the records that could not be used and are not in [settings]. */
    data class Loaded(val settings: CockpitSettings, val skipped: Int) : ReadResult

    /** A file is there, but it could not be read. Nothing may write over it. */
    data class Failed(val message: String) : ReadResult
}

sealed interface SetAsideResult {
    data class Kept(val fileName: String) : SetAsideResult
    data object NoFile : SetAsideResult
    data object Failed : SetAsideResult
}

/** The saved settings. No call throws, except when it is cancelled. */
interface SettingsStore {
    suspend fun read(): ReadResult

    /** Returns true when [settings] is on the disk. */
    suspend fun write(settings: CockpitSettings): Boolean

    /** Moves the file out of the way under another name. No file is ever deleted. */
    suspend fun setAside(): SetAsideResult

    /** Copies the file under another name. Returns false when there is a file and no copy. */
    suspend fun keepCopy(): Boolean
}

/** [SettingsStore] on a Preferences DataStore file in [folder]. */
class DataStoreSettings(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    folder: () -> Path = { pingyDataStoreDir().toPath() },
) : SettingsStore {

    private class OpenFile(val prefs: DataStore<Preferences>, val job: Job)

    private val files = FileSystem.SYSTEM
    private val folder by lazy(folder)
    private val file get() = folder / STORE_FILE_NAME

    /** Guards [open]. DataStore allows one open instance for a file. */
    private val lock = Mutex()
    private var open: OpenFile? = null

    override suspend fun read(): ReadResult = onDisk(ReadResult::Failed) {
        try {
            val result = decodeSettings(openFile().prefs.data.first())
            // Damaged bytes can pass as a file without any key. The app always writes some.
            if (result == ReadResult.Empty && hasBytes()) throw IOException("the file holds no settings")
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // DataStore can cache a failed read, so the next try opens the file again.
            closeFile()
            throw e
        }
    }

    override suspend fun write(settings: CockpitSettings): Boolean = onDisk({ false }) {
        openFile().prefs.edit { prefs ->
            prefs[KEY_INITIALIZED] = true
            prefs[KEY_PANELS] = json.encodeToString(settings.panels)
            prefs[KEY_STYLE] = settings.graphStyle.name
            prefs[KEY_LAYOUT] = settings.layout.name
            prefs[KEY_REDUCE_MOTION] = settings.reduceMotion
        }
        true
    }

    override suspend fun setAside(): SetAsideResult = onDisk({ SetAsideResult.Failed }) {
        closeFile()
        if (!files.exists(file)) return@onDisk SetAsideResult.NoFile
        val kept = freeName()
        files.atomicMove(file, kept)
        SetAsideResult.Kept(kept.name)
    }

    override suspend fun keepCopy(): Boolean = onDisk({ false }) {
        if (files.exists(file)) files.copy(file, freeName())
        true
    }

    /**
     * Runs [work] on [dispatcher] and turns an error into [failed].
     *
     * DataStore runs each edit in the context of its caller. A caller on the main thread would let
     * a blocked main thread hold up every later write, so no work here depends on the caller.
     */
    private suspend fun <T> onDisk(failed: (String) -> T, work: suspend () -> T): T = withContext(dispatcher) {
        lock.withLock {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggye("DataStoreSettings: ${e.message}", e)
                failed(e.message ?: e::class.simpleName ?: "unknown error")
            }
        }
    }

    private fun hasBytes(): Boolean = (files.metadataOrNull(file)?.size ?: 0L) > 0L

    private fun openFile(): OpenFile = open ?: run {
        val job = SupervisorJob()
        val prefs = PreferenceDataStoreFactory.createWithPath(scope = CoroutineScope(dispatcher + job)) { file }
        OpenFile(prefs, job).also { open = it }
    }

    /** DataStore refuses a second instance until the job of the first one is complete. */
    private suspend fun closeFile() {
        open?.job?.cancelAndJoin()
        open = null
    }

    private fun freeName(): Path =
        generateSequence(0) { it + 1 }
            .map { n -> folder / (if (n == 0) "$STORE_FILE_NAME.bak" else "$STORE_FILE_NAME.bak$n") }
            .first { !files.exists(it) }
}

/** An unknown style name reads as "no own style" instead of making the record unreadable. */
private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

internal val KEY_PANELS = stringPreferencesKey("panels")
internal val KEY_STYLE = stringPreferencesKey("graph_style")
internal val KEY_LAYOUT = stringPreferencesKey("panel_layout")
internal val KEY_INITIALIZED = booleanPreferencesKey("initialized")
internal val KEY_REDUCE_MOTION = booleanPreferencesKey("reduce_motion")

/** A full cockpit needs a few thousand characters. A longer list is not one this app wrote. */
private const val MAX_PANELS_JSON_CHARS = 64_000

/** Files of the first releases have no `initialized` mark, so any other key counts as one. */
internal fun decodeSettings(prefs: Preferences): ReadResult {
    val encoded = prefs[KEY_PANELS]
    val used = prefs[KEY_INITIALIZED] == true ||
        encoded != null || prefs[KEY_STYLE] != null || prefs[KEY_LAYOUT] != null
    if (!used) return ReadResult.Empty
    if (encoded != null && encoded.length > MAX_PANELS_JSON_CHARS) {
        return ReadResult.Failed("saved panel list is too large to trust")
    }

    val records = encoded?.let { json.parseToJsonElement(it).jsonArray }.orEmpty()
    val panels = records.mapNotNull(::decodePanel)
        .distinctBy { canonicalTargetKey(it.host) }
        .take(Limits.MAX_PANELS)
    val default = CockpitSettings()
    return ReadResult.Loaded(
        settings = CockpitSettings(
            panels = panels,
            graphStyle = GraphStyle.entries.find { it.name == prefs[KEY_STYLE] } ?: default.graphStyle,
            layout = PanelLayout.entries.find { it.name == prefs[KEY_LAYOUT] } ?: default.layout,
            reduceMotion = prefs[KEY_REDUCE_MOTION] == true,
        ),
        skipped = records.size - panels.size,
    )
}

/** One record at a time, so a broken one costs only itself. */
private fun decodePanel(record: JsonElement): PanelSettings? = try {
    json.decodeFromJsonElement<PanelSettings>(record).validated()
} catch (_: IllegalArgumentException) {
    null
}
