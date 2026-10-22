package com.yuroyami.pingy.buildplugins.legaltexts

import org.jetbrains.amper.plugins.ExecutionAvoidance
import org.jetbrains.amper.plugins.Input
import org.jetbrains.amper.plugins.Output
import org.jetbrains.amper.plugins.TaskAction
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo
import kotlin.io.path.walk

/** The files that the copy must hold: the path in the copy, mapped to the source file. */
@OptIn(ExperimentalPathApi::class)
private fun expected(files: List<Path>, licensesDir: Path): Map<String, Path> = buildMap {
    files.forEach {
        check(it.isRegularFile()) { "The legal text $it does not exist." }
        put(it.name, it)
    }
    check(licensesDir.isDirectory()) { "The licence folder $licensesDir does not exist." }
    licensesDir.walk().filter { it.isRegularFile() && !it.name.startsWith(".") }.forEach {
        put("licenses/" + it.relativeTo(licensesDir).invariantSeparatorsPathString, it)
    }
}

/**
 * Replaces [copyDir] with copies of [files] and of [licensesDir] (as `licenses/`). The Compose resources
 * of the module hold [copyDir], so Android, iOS and the desktop app package the same texts.
 */
@OptIn(ExperimentalPathApi::class)
@TaskAction(ExecutionAvoidance.Disabled)
fun syncLegalTexts(
    @Input files: List<Path>,
    @Input licensesDir: Path,
    @Output copyDir: Path,
) {
    val wanted = expected(files, licensesDir)
    copyDir.deleteRecursively()
    for ((relative, source) in wanted) source.copyTo(copyDir.resolve(relative).apply { parent.createDirectories() })
    println("Wrote ${wanted.size} legal texts into $copyDir. Commit them.")
}

/** Fails when [copyDir] misses a legal text, holds an extra file, or a copy differs from its source. */
@OptIn(ExperimentalPathApi::class)
@TaskAction
fun checkLegalTexts(
    @Input files: List<Path>,
    @Input licensesDir: Path,
    // The copies are a baseline: reading them must not make `sync` run first.
    @Input(inferTaskDependency = false) copyDir: Path,
) {
    val wanted = expected(files, licensesDir)
    val present = if (copyDir.exists()) {
        copyDir.walk().filter { it.isRegularFile() && !it.name.startsWith(".") }
            .associateBy { it.relativeTo(copyDir).invariantSeparatorsPathString }
    } else {
        emptyMap()
    }
    val wrong = buildList {
        for ((relative, source) in wanted) {
            val copy = present[relative]
            when {
                copy == null -> add("missing: $relative")
                !copy.readBytes().contentEquals(source.readBytes()) -> add("differs from $source: $relative")
            }
        }
        (present.keys - wanted.keys).sorted().forEach { add("no source file: $it") }
    }
    check(wrong.isEmpty()) {
        "The legal texts in $copyDir are not current:\n  " + wrong.joinToString("\n  ") +
            "\nRun `./kotlin do syncLegalTexts` and commit the files."
    }
    println("${wanted.size} legal texts in $copyDir match their source files.")
}
