package com.yuroyami.pingy.probe

import com.yuroyami.pingy.logic.LocalFault
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow

/**
 * The one clock of the probe loop, the history and the graph, in microseconds.
 *
 * It keeps counting while the device sleeps, so a sleep is a real gap in the history.
 */
fun interface CoreClock {
    fun nowUs(): Long
}

/** What the user can change on a running target. An [intervalMs] of 0 is the automatic rate. */
data class ProbeSettings(val intervalMs: Long, val payloadBytes: Int)

/** Probes every target of the app. The app has one runner, and only its loop writes the histories. */
interface ProbeRunner {
    val clock: CoreClock

    /** Adds a target. It probes only while it is [active] and the app is in the foreground. */
    fun add(host: String, settings: ProbeSettings, active: Boolean): ProbeHandle

    /** The job completes when every engine follows the new state. After `false`, no socket is open. */
    fun setForeground(foreground: Boolean): Job

    /** The device moved to another network. Every target checks its address and socket again. */
    fun networkChanged()
}

/** One target of a [ProbeRunner]. Every call returns at once and is safe from any thread. */
interface ProbeHandle {
    val host: String
    val history: PingHistory
    val status: StateFlow<ProbeStatus>

    fun update(settings: ProbeSettings)
    fun setActive(active: Boolean)

    /** Stops the target for good. The job completes when its socket is closed. */
    fun remove(): Job
}

enum class ProbePhase { PAUSED, RESOLVING, PROBING, RETRYING, UNSUPPORTED }

/** [address] is the numeric address in use. [fault] is null when nothing is wrong on this device. */
data class ProbeStatus(
    val phase: ProbePhase,
    val address: String? = null,
    val fault: ProbeFault? = null,
)

/** A problem on this device, never packet loss. [errno] is 0 when the system gave no reason. */
data class ProbeFault(val kind: LocalFault, val errno: Int = 0)
