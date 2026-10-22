package com.yuroyami.pingy.buildplugins.icmpnative

import org.jetbrains.amper.plugins.Configurable

@Configurable
interface IcmpNativeSettings {
    /** The JNI wrapper, relative to the module directory. */
    val jniSource: String get() = "native/icmp_ping.c"

    /** The folder with icmp_core.h, relative to the module directory. cinterop reads the same folder. */
    val includeDir: String get() = "cinterop@ios/include"

    /** The C protocol tests, relative to the module directory. */
    val testSource: String get() = "native/test/icmp_core_test.c"

    /** The oldest macOS version that loads the JVM library. */
    val minMacos: String get() = "11.0"
}
