package com.yuroyami.pingy.ui.harness

import org.junit.jupiter.api.Assumptions
import java.io.File
import kotlin.test.fail

/** The tests run in `shared/`, so this is the `build` folder of the project. */
private val buildDir = File("../build")

/**
 * Pictures of whole screens, kept on this machine only.
 *
 * Text looks different on each operating system, so the pictures are never committed. To record new
 * ones, make the [folder] and run the tests. Without the folder, a check is reported as skipped.
 */
class Baseline(private val folder: File) {

    /** Compares [picture] with the stored one. When there is none, the check is skipped, never passed. */
    fun check(name: String, picture: PixelImage, near: Near? = null) {
        val file = File(folder, "$name.png")
        if (!folder.isDirectory) Assumptions.abort<Unit>("skipped, no baseline: make $folder to record one")
        if (!file.exists()) {
            picture.writePng(file)
            Assumptions.abort<Unit>("skipped, no baseline: recorded $name now")
        }
        val hint = "If you want the change, delete $file."
        val result = requireSame(name, PixelImage.readPng(file), picture, near = near, hint = hint)
        println("baseline matched: $name: $result")
    }

    companion object {
        val OfThisMachine = Baseline(File(buildDir, "ui-baseline").canonicalFile)
    }
}

/** Fails, and leaves both pictures and their difference in `build/ui-failures`, when they differ. */
fun requireSame(
    name: String,
    expected: PixelImage,
    actual: PixelImage,
    tolerance: Int = 0,
    near: Near? = null,
    hint: String = "",
): PixelDiff {
    val result = diff(expected, actual, tolerance, near)
    if (result.outside > 0) {
        val folder = File(buildDir, "ui-failures")
        expected.writePng(File(folder, "$name-expected.png"))
        actual.writePng(File(folder, "$name-actual.png"))
        diffPicture(expected, actual, tolerance, near).writePng(File(folder, "$name-diff.png"))
        fail("$name: $result. Pictures: ${folder.canonicalPath}. $hint")
    }
    return result
}
