package com.yuroyami.pingy.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How long the settings must stay unchanged before they are saved. */
private const val SAVE_DELAY_MS = 400L

/** The waits between the tries of one save. After the last one, the user is told. */
private val RETRY_WAITS_MS = listOf(500L, 1_000L, 1_500L)

/**
 * The only code that writes the settings.
 *
 * It exists only after a successful read, so nothing can overwrite a file that was not read. It
 * works in [scope], which must not need the main thread and must live as long as the process.
 *
 * @param onDisk what the file holds, or null when the next value has to be written in any case.
 * @param copyFirst keeps a copy of the file before the first write, because it holds more than the app could read.
 * @param onFailing runs in [scope]: with true when the last retry failed, then with false once nothing is left to save.
 */
@OptIn(FlowPreview::class)
internal class SettingsWriter(
    private val store: SettingsStore,
    private val scope: CoroutineScope,
    private var onDisk: CockpitSettings?,
    private var copyFirst: Boolean,
    private val onFailing: (Boolean) -> Unit,
) {
    private val newest = MutableStateFlow(onDisk)

    /** Guards [onDisk], [copyFirst] and [isFailing], and keeps the writes in order. */
    private val lock = Mutex()
    private var isFailing = false

    init {
        scope.launch { newest.debounce(SAVE_DELAY_MS).collect { save() } }
    }

    /** Saves [settings] after a short quiet time. */
    fun offer(settings: CockpitSettings) {
        newest.value = settings.remembered()
    }

    /** Tries again after the last retry failed. */
    fun retry() {
        scope.launch { save() }
    }

    /** Saves now. Returns true when the newest settings are on the disk. */
    suspend fun flush(): Boolean = scope.async { writeNewest() }.await()

    private suspend fun save() {
        for (wait in RETRY_WAITS_MS) {
            if (writeNewest()) return
            delay(wait)
        }
        writeNewest(isLastTry = true)
    }

    private suspend fun writeNewest(isLastTry: Boolean = false): Boolean = lock.withLock {
        val isSaved = bringToDisk()
        if (isSaved && isFailing || !isSaved && isLastTry) {
            isFailing = !isSaved
            onFailing(isFailing)
        }
        isSaved
    }

    private suspend fun bringToDisk(): Boolean {
        val wanted = newest.value ?: return true
        if (wanted == onDisk) return true
        if (copyFirst && !store.keepCopy()) return false
        copyFirst = false
        if (!store.write(wanted)) return false
        onDisk = wanted
        return true
    }
}
