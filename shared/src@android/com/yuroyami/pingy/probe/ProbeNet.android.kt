package com.yuroyami.pingy.probe

import android.os.SystemClock
import com.yuroyami.pingy.utils.PowerState
import com.yuroyami.pingy.utils.currentPowerState

internal actual fun platformProbeNet(): ProbeNet = JniProbeNet

/** [NativeProbe] behind the interface of the probe loop. */
private object JniProbeNet : ProbeNet {
    override val available: Boolean get() = NativeProbe.loaded

    // The read end and the write end of the wake pipe. Without a pipe, a command waits for the end of the running wait.
    private val wakePipe = intArrayOf(-1, -1).also { if (NativeProbe.loaded) NativeProbe.wakeOpen(it) }

    // The clock has to run without the library too, because the graph reads it.
    override fun nowUs(): Long = if (NativeProbe.loaded) NativeProbe.nowUs() else SystemClock.elapsedRealtimeNanos() / 1_000

    override fun open(address: String): Int = NativeProbe.open(address)

    override fun send(fd: Int, v6: Boolean, nonce: Long, token: Int, payloadBytes: Int): Long =
        NativeProbe.send(fd, v6, nonce, token, payloadBytes)

    override fun wait(fds: IntArray, nonces: LongArray, count: Int, budgetMs: Int, events: LongArray): Int =
        NativeProbe.waitEvents(fds, nonces, count, wakePipe[0], budgetMs, events)

    override fun wake() {
        if (wakePipe[1] >= 0) NativeProbe.wake(wakePipe[1])
    }

    override fun close(fd: Int) = NativeProbe.close(fd)

    override fun resolve(host: String): List<String> = NativeProbe.resolve(host).lines().filter { it.isNotEmpty() }

    override fun errorClass(errno: Int): NetError = NetError.entries[NativeProbe.errnoClass(errno)]

    override fun powerState(): PowerState = currentPowerState()
}
