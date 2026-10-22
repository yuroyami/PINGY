package com.yuroyami.pingy.buildplugins.desktoppackage

import org.jetbrains.amper.plugins.Configurable
import java.nio.file.Path

@Configurable
interface DesktopPackageSettings {
    /** Name of the app and of the installer. */
    val packageName: String

    /** Version of the installer, such as `1.0.0`. jpackage needs a first number above 0. */
    val packageVersion: String

    val description: String?

    val vendor: String?

    /** macOS bundle identifier. */
    val macBundleId: String?

    /** Debian package name. */
    val linuxPackageName: String?

    /** JVM options that the launcher passes to the app, after the Compose defaults. */
    val jvmArgs: List<String> get() = emptyList()

    /**
     * JDK modules of the bundled runtime. When the list is empty, jpackage bundles its default set,
     * which is every JDK module that exports an API.
     */
    val modules: List<String> get() = emptyList()

    /** Icons, relative to the module directory. */
    val macIcon: Path?
    val linuxIcon: Path?

    /** String keys added to the macOS Info.plist, such as usage descriptions. */
    val macInfoPlistKeys: Map<String, String> get() = emptyMap()
}
