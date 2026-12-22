package com.yuroyami.pingy.ui.harness

import androidx.compose.ui.geometry.Rect
import org.junit.jupiter.api.io.TempDir
import org.opentest4j.TestAbortedException
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A picture that nobody compared must never look like a picture that matched. */
class BaselineTest {

    @TempDir
    lateinit var temp: File

    private val picture = picture(shade = 100)

    @Test
    fun without_the_folder_the_check_is_skipped() {
        val skipped = assertFailsWith<TestAbortedException> { Baseline(File(temp, "none")).check("a", picture) }
        assertContains(skipped.message.orEmpty(), "skipped, no baseline")
        assertTrue(temp.list().orEmpty().isEmpty(), "nothing may be recorded without the folder")
    }

    @Test
    fun the_first_run_records_the_picture_and_is_skipped() {
        val skipped = assertFailsWith<TestAbortedException> { Baseline(temp).check("a", picture) }
        assertContains(skipped.message.orEmpty(), "skipped, no baseline")
        Baseline(temp).check("a", picture)
    }

    @Test
    fun another_picture_fails() {
        assertFailsWith<TestAbortedException> { Baseline(temp).check("a", picture) }
        assertFailsWith<AssertionError> { Baseline(temp).check("a", picture(shade = 101)) }
    }

    @Test
    fun a_small_difference_passes_only_where_it_is_allowed() {
        val other = picture(shade = 100, corner = 102)
        fun outside(bounds: Rect, tolerance: Int) = diff(picture, other, near = Near(bounds, tolerance)).outside
        assertTrue(outside(Rect(0f, 0f, 1f, 1f), tolerance = 2) == 0)
        assertTrue(outside(Rect(0f, 0f, 1f, 1f), tolerance = 1) == 1)
        assertTrue(outside(Rect(1f, 0f, 4f, 4f), tolerance = 2) == 1)
    }

    /** Four by four pixels in one grey, with another grey in the top left corner. */
    private fun picture(shade: Int, corner: Int = shade) = PixelImage(
        width = 4,
        height = 4,
        rgba = ByteArray(64) { if (it % 4 == 3) -1 else (if (it < 4) corner else shade).toByte() },
    )
}
