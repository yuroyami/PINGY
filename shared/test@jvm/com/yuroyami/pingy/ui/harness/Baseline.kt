package com.yuroyami.pingy.ui.harness

import java.io.File
import kotlin.test.fail

/** The tests run in `shared/`, so this is the `build` folder of the project. */
private val buildDir = File("../build")

/**
 * Pictures of whole screens, kept in `build/ui-baseline` on this machine only.
 *
 * Text looks different on each operating system, so the pictures are never committed. Delete the
 * folder and run the tests on the old code to take a new baseline, then run them on the new code.
 */
object Baseline {
    private val folder = File(buildDir, "ui-baseline")

    /** Compares [picture] with the stored one, or stores it when there is none. */
    fun check(name: String, picture: PixelImage) {
        val file = File(folder, "$name.png")
        if (!file.exists()) {
            picture.writePng(file)
            println("baseline stored: $name")
            return
        }
        requireSame(name, PixelImage.readPng(file), picture, hint = "If you want the change, delete $file.")
        println("baseline matched: $name")
    }
}

/** Fails, and leaves both pictures and their difference in `build/ui-failures`, when they differ. */
fun requireSame(
    name: String,
    expected: PixelImage,
    actual: PixelImage,
    tolerance: Int = 0,
    hint: String = "",
): PixelDiff {
    val result = diff(expected, actual, tolerance)
    if (result.outside > 0) {
        val folder = File(buildDir, "ui-failures")
        expected.writePng(File(folder, "$name-expected.png"))
        actual.writePng(File(folder, "$name-actual.png"))
        diffPicture(expected, actual, tolerance).writePng(File(folder, "$name-diff.png"))
        fail("$name: $result. Pictures: ${folder.canonicalPath}. $hint")
    }
    return result
}
