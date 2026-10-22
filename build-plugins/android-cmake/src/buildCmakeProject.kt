package com.yuroyami.pingy.buildplugins.androidcmake

import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.Path
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.isDirectory
import kotlin.io.path.isExecutable
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.walk

/**
 * Configures and builds the CMake project in [sourceDir] once per ABI, with the NDK's toolchain file and
 * the SDK's CMake and Ninja. The shared libraries land in `[jniLibsDir]/<abi>/`, stripped like the Android
 * Gradle plugin did, where the Android build packages them. The shared source folders of [settings] are only inputs: the CMake project reads them by relative path.
 * The Android SDK comes from ANDROID_HOME, then ANDROID_SDK_ROOT, as for the toolchain itself.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction
fun buildCmakeProject(
    // The settings hold the shared source folders, so they are an input too.
    @Input settings: AndroidCmakeSettings,
    minSdk: Int,
    @Input sourceDir: Path,
    @Output jniLibsDir: Path,
    @Output workDir: Path,
) {
    val sdk = androidSdk()
    val ndk = sdk.resolve("ndk/${settings.ndkVersion}")
    val cmakeBin = sdk.resolve("cmake/${settings.cmakeVersion}/bin")
    val cmake = cmakeBin.resolve("cmake")
    val ninja = cmakeBin.resolve("ninja")
    check(ndk.isDirectory()) { "NDK ${settings.ndkVersion} is not installed in $sdk/ndk. Install it with sdkmanager." }
    check(cmake.isExecutable() && ninja.isExecutable()) {
        "CMake ${settings.cmakeVersion} is not installed in $sdk/cmake. Install it with sdkmanager."
    }
    settings.sharedSourceDirs.forEach { check(it.isDirectory()) { "The shared source folder $it does not exist." } }

    jniLibsDir.deleteRecursively()
    for (abi in settings.abis) {
        // A fresh configure every time, so a new NDK or CMake version never reuses a stale CMakeCache.txt.
        val buildDir = workDir.resolve(abi).apply { deleteRecursively() }
        val libraryDir = jniLibsDir.resolve(abi).createDirectories()
        run(
            cmake.absolutePathString(),
            "-S", sourceDir.absolutePathString(),
            "-B", buildDir.absolutePathString(),
            "-G", "Ninja",
            "-DCMAKE_MAKE_PROGRAM=${ninja.absolutePathString()}",
            "-DCMAKE_TOOLCHAIN_FILE=${ndk.resolve("build/cmake/android.toolchain.cmake").absolutePathString()}",
            "-DANDROID_ABI=$abi",
            "-DANDROID_PLATFORM=android-$minSdk",
            "-DCMAKE_BUILD_TYPE=${settings.buildType}",
            "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=${libraryDir.absolutePathString()}",
        )
        run(cmake.absolutePathString(), "--build", buildDir.absolutePathString())
    }
    // The NDK compiles with -g. The Android Gradle plugin stripped the libraries before packaging, so do the same.
    val strip = ndk.resolve("toolchains/llvm/prebuilt").listDirectoryEntries()
        .map { it.resolve("bin/llvm-strip") }.firstOrNull { it.isExecutable() }
        ?: error("No llvm-strip in $ndk/toolchains/llvm/prebuilt.")
    jniLibsDir.walk().filter { it.name.endsWith(".so") }.forEach {
        run(strip.absolutePathString(), "--strip-unneeded", it.absolutePathString())
    }
}

private fun androidSdk(): Path {
    val candidates = listOfNotNull(
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
        System.getProperty("user.home") + "/Library/Android/sdk",
    ).map { Path(it) }
    return candidates.firstOrNull { it.isDirectory() }
        ?: error("No Android SDK found. Set ANDROID_HOME. Tried: $candidates")
}

private fun run(vararg command: String) {
    val process = ProcessBuilder(*command).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().forEachLine(::println)
    val exit = process.waitFor()
    check(exit == 0) { "Exit code $exit: ${command.joinToString(" ")}" }
}
