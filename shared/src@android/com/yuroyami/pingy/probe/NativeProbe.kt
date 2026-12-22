package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.loggye

/** The calls into `libpingy_icmp.so`, which the NDK builds from `shared/native/icmp_ping.c`. */
internal object NativeProbe {

    /** False when the library is missing or refuses to load. */
    val loaded: Boolean = runCatching { System.loadLibrary("pingy_icmp") }
        .onFailure { loggye("NativeProbe: libpingy_icmp did not load", it) }
        .isSuccess

    @JvmStatic external fun nowUs(): Long
    @JvmStatic external fun open(address: String): Int
    @JvmStatic external fun send(fd: Int, v6: Boolean, nonce: Long, token: Int, payload: Int): Long
    @JvmStatic external fun waitEvents(
        fds: IntArray, nonces: LongArray, count: Int, wakeFd: Int, budgetMs: Int, events: LongArray,
    ): Int
    @JvmStatic external fun wakeOpen(ends: IntArray): Int
    @JvmStatic external fun wake(fd: Int)
    @JvmStatic external fun close(fd: Int)
    @JvmStatic external fun errnoClass(errno: Int): Int
    @JvmStatic external fun resolve(host: String): String
}
