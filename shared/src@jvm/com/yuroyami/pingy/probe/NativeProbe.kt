package com.yuroyami.pingy.probe

import com.yuroyami.pingy.utils.loggyw
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The calls into `libpingy_icmp`, which the icmp-native build plugin compiles for the host from
 * `shared/native/icmp_ping.c` and puts in the jar.
 *
 * It works on macOS and Linux. On Linux, `net.ipv4.ping_group_range` must contain a group of the user.
 */
internal object NativeProbe {

    /** False on Windows, on an unknown processor, or when the library does not load. */
    val loaded: Boolean = runCatching { load() }
        .onFailure { loggyw("NativeProbe: no ICMP sockets on this host: ${it.message}") }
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

    /** Copies the library of this host from the jar to a file that only this user can write, and loads it. */
    private fun load() {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val (folder, extension) = when {
            "mac" in os || "darwin" in os -> "darwin" to "dylib"
            "linux" in os -> "linux" to "so"
            else -> error("unsupported system: $os")
        }
        val processor = when (arch) {
            "aarch64", "arm64" -> "arm64"
            "x86_64", "amd64" -> "x86_64"
            else -> error("unsupported processor: $arch")
        }
        val resource = "/native/$folder-$processor/libpingy_icmp.$extension"
        val stream = NativeProbe::class.java.getResourceAsStream(resource) ?: error("not in the jar: $resource")
        val file = Files.createTempFile("libpingy_icmp-", ".$extension")
        file.toFile().deleteOnExit()
        stream.use { Files.copy(it, file, StandardCopyOption.REPLACE_EXISTING) }
        System.load(file.toAbsolutePath().toString())
    }
}
