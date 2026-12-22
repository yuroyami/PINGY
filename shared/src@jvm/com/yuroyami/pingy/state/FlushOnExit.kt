package com.yuroyami.pingy.state

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Saves the last edits before the process ends: a closed window, Quit in the menu or the Dock, logout and SIGTERM. */
fun Cockpit.flushOnExit() = Runtime.getRuntime().addShutdownHook(Thread { flushBlocking() })

/** Waits for the disk, but not longer than [limit]. Returns true when the newest settings are saved. */
fun Cockpit.flushBlocking(limit: Duration = 2.seconds): Boolean =
    runBlocking { withTimeoutOrNull(limit) { flush() } ?: false }
