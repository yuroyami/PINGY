package com.yuroyami.pingy.buildplugins.androidcmake

import org.jetbrains.amper.plugins.Configurable
import java.nio.file.Path

@Configurable
interface AndroidCmakeSettings {
    /** NDK version, a folder name under `<Android SDK>/ndk`. */
    val ndkVersion: String

    /** CMake version, a folder name under `<Android SDK>/cmake`. That folder also holds `ninja`. */
    val cmakeVersion: String

    /** Android ABIs to build, such as `arm64-v8a`. */
    val abis: List<String> get() = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

    /** CMAKE_BUILD_TYPE. Release has no debug info, so the package needs no strip step. */
    val buildType: String get() = "Release"

    /**
     * Folders outside cpp/ that the CMake project reads, relative to the module directory.
     * A change in one of them makes the build run again.
     */
    val sharedSourceDirs: List<Path> get() = emptyList()
}
