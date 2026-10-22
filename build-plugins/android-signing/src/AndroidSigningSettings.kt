package com.yuroyami.pingy.buildplugins.androidsigning

import org.jetbrains.amper.plugins.Configurable
import java.nio.file.Path

@Configurable
interface AndroidSigningSettings {
    /** Files and folders that hold signing secrets, relative to the module directory. A missing one is skipped. */
    val privateFiles: List<Path>
}
