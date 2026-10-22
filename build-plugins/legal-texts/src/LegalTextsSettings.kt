package com.yuroyami.pingy.buildplugins.legaltexts

import org.jetbrains.amper.plugins.Configurable
import java.nio.file.Path

@Configurable
interface LegalTextsSettings {
    /** Files that go into `composeResources/files/legal/`, relative to the module directory. */
    val files: List<Path>

    /** Folder with the dependency licences, relative to the module directory. It goes into `files/legal/licenses/`. */
    val licensesDir: Path
}
