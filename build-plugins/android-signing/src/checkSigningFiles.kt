package com.yuroyami.pingy.buildplugins.androidsigning

import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.exists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.walk

/** The permission bits that give another account access to a file. */
private val OTHER_ACCOUNTS = setOf(
    PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE,
    PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE, PosixFilePermission.OTHERS_EXECUTE,
)

/**
 * Prints a warning for each file in [privateFiles] (folders file by file) that another account on this
 * machine can access. The task reads only the file modes, never the contents. It does not stop the build.
 * On a file system without POSIX permissions it checks nothing.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction
fun checkSigningFiles(
    // No task writes these files, so there is nothing to run first.
    @Input(inferTaskDependency = false) privateFiles: List<Path>,
) {
    val files = privateFiles.filter { it.exists() }.flatMap { path ->
        if (path.isDirectory()) path.walk().filter { it.isRegularFile() }.toList() else listOf(path)
    }
    val open = files.filter { file ->
        val modes = runCatching { file.getPosixFilePermissions() }.getOrNull() ?: return@filter false
        modes.any { it in OTHER_ACCOUNTS }
    }
    for (file in open) println("WARNING: $file is readable by other accounts. Run: chmod 600 \"$file\"")
    println("Signing files: ${files.size} checked, ${open.size} readable by other accounts.")
}
