package com.yuroyami.pingy.buildplugins.icmpnative

import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readLines

private val osName = System.getProperty("os.name").lowercase()
private val isMac = "mac" in osName
private val isLinux = "linux" in osName

/** The folder name that NativeIcmpPing looks for: `arm64` or `x86_64`, or null for another CPU. */
private val archDir: String? = System.getProperty("os.arch").lowercase().let {
    when {
        "aarch64" in it || "arm64" in it -> "arm64"
        "x86_64" in it || "amd64" in it -> "x86_64"
        else -> null
    }
}

/**
 * Compiles [source] with the host `cc` into `native/<os>-<arch>/libpingy_icmp.<ext>` under [outputDir],
 * where NativeIcmpPing (src@jvm) loads it from the jar. The JNI headers come from a JDK of [jdkVersion].
 * On Windows the output stays empty: Winsock has no SOCK_DGRAM ICMP socket, so the JVM reports the
 * library as unavailable there.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction
fun buildJvmLibrary(
    @Input source: Path,
    @Input includeDir: Path,
    jdkVersion: Int,
    minMacos: String,
    @Output outputDir: Path,
) {
    outputDir.deleteRecursively()
    outputDir.createDirectories()
    val platform = when {
        isMac -> "darwin"
        isLinux -> "linux"
        else -> null
    }
    if (platform == null || archDir == null) {
        println("No JVM ICMP library for ${System.getProperty("os.name")} ${System.getProperty("os.arch")}.")
        return
    }
    val jdk = findJdkWithJni(jdkVersion)
    val library = outputDir.resolve("native/$platform-$archDir/libpingy_icmp.${if (isMac) "dylib" else "so"}")
    library.parent.createDirectories()
    val command = buildList {
        addAll(listOf("cc", "-shared", "-fPIC", "-O2", "-fvisibility=hidden", "-Wall", "-Wextra"))
        add("-I${includeDir.absolutePathString()}")
        add("-I${jdk.resolve("include").absolutePathString()}")
        add("-I${jdk.resolve("include/$platform").absolutePathString()}")
        if (isMac) {
            // A stable identity instead of the build machine's absolute path and SDK.
            addAll(listOf("-install_name", "@rpath/libpingy_icmp.dylib", "-mmacosx-version-min=$minMacos"))
        }
        addAll(listOf("-o", library.absolutePathString(), source.absolutePathString()))
    }
    run(command)
    println("JVM ICMP library: $library")
}

/**
 * Compiles the C protocol tests in [source] with AddressSanitizer and UndefinedBehaviorSanitizer, then runs
 * them. The check fails when a test fails or a sanitizer reports an error. `-std=gnu11`, because glibc hides
 * getaddrinfo and struct addrinfo under `-std=c11`.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction(ExecutionAvoidance.Disabled)
fun runNativeTest(
    @Input source: Path,
    @Input includeDir: Path,
    @Output workDir: Path,
) {
    workDir.deleteRecursively()
    workDir.createDirectories()
    val binary = workDir.resolve("icmp_core_test")
    run(
        listOf(
            "cc", "-std=gnu11", "-Wall", "-Wextra", "-Werror", "-fsanitize=address,undefined",
            "-I${includeDir.absolutePathString()}", "-o", binary.absolutePathString(), source.absolutePathString(),
        ),
    )
    run(listOf(binary.absolutePathString()))
}

/**
 * A JDK with `include/jni.h`: PINGY_JNI_JAVA_HOME, then a JDK of [major] in the toolchain cache, then any
 * JDK there, then JAVA_HOME and the JVM that runs this task. JNI headers are the same across versions.
 */
private fun findJdkWithJni(major: Int): Path {
    val home = System.getProperty("user.home")
    val caches = listOfNotNull(
        "$home/Library/Caches/JetBrains/Kotlin/extract.cache",
        "$home/.cache/JetBrains/Kotlin/extract.cache",
    ).map { Path(it) }.filter { it.isDirectory() }
    // Each archive is extracted to <cache>/<archive>.d/<jdk folder>, with the JDK home there or in Contents/Home.
    val cached = caches.asSequence()
        .flatMap { cache -> cache.listDirectoryEntries().filter { it.isDirectory() }.asSequence() }
        .flatMap { archive -> archive.listDirectoryEntries().filter { it.isDirectory() }.asSequence() }
        .flatMap { folder -> sequenceOf(folder, folder.resolve("Contents/Home")) }
        .filter { it.hasJni() }
        .toList()
    val candidates = listOfNotNull(System.getenv("PINGY_JNI_JAVA_HOME")?.let(::Path)) +
        cached.filter { it.majorVersion() == major.toString() } + cached +
        listOfNotNull(System.getenv("JAVA_HOME")?.let(::Path), Path(System.getProperty("java.home")))
    return candidates.firstOrNull { it.hasJni() }
        ?: error("No JDK with include/jni.h found. Build a JVM module once, or set PINGY_JNI_JAVA_HOME.")
}

private fun Path.hasJni() = resolve("include/jni.h").exists()

private fun Path.majorVersion(): String? = resolve("release").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.startsWith("JAVA_VERSION=") }?.substringAfter('=')?.trim('"')?.substringBefore('.')

private fun run(command: List<String>) {
    println("> " + command.joinToString(" "))
    val process = ProcessBuilder(command).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().forEachLine(::println)
    val exit = process.waitFor()
    check(exit == 0) { "Exit code $exit: ${command.first()}" }
}
