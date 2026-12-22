package com.yuroyami.pingy.ui.harness

import androidx.compose.ui.geometry.Rect
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** The pixels of one render, 8 bits per channel, in RGBA order. */
class PixelImage(val width: Int, val height: Int, val rgba: ByteArray) {

    /** The part inside [left], [top], [right], [bottom], in pixels. */
    fun crop(left: Int, top: Int, right: Int, bottom: Int): PixelImage {
        val w = right - left
        val out = ByteArray(w * (bottom - top) * 4)
        for (y in top until bottom) {
            rgba.copyInto(out, (y - top) * w * 4, (y * width + left) * 4, (y * width + right) * 4)
        }
        return PixelImage(w, bottom - top, out)
    }

    /** How many different colours the picture holds. A blank picture has one. */
    fun colorCount(): Int {
        val seen = HashSet<Int>()
        for (i in rgba.indices step 4) {
            seen += (rgba[i].toInt() and 0xff shl 16) or (rgba[i + 1].toInt() and 0xff shl 8) or
                (rgba[i + 2].toInt() and 0xff)
        }
        return seen.size
    }

    fun writePng(file: File) {
        file.parentFile.mkdirs()
        val image = Image.makeRaster(infoOf(width, height), rgba, width * 4)
        file.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        image.close()
    }

    companion object {
        private fun infoOf(width: Int, height: Int) =
            ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)

        fun of(image: Image): PixelImage {
            val bitmap = Bitmap()
            bitmap.allocPixels(infoOf(image.width, image.height))
            check(image.readPixels(bitmap, 0, 0)) { "Skia gave no pixels" }
            val bytes = bitmap.readPixels()!!
            bitmap.close()
            return PixelImage(image.width, image.height, bytes)
        }

        fun readPng(file: File): PixelImage = Image.makeFromEncoded(file.readBytes()).use { of(it) }
    }
}

/** What is different between two pictures of the same size. */
class PixelDiff(
    /** The largest difference in one channel, 0 to 255. */
    val worst: Int,
    /** Pixels where one channel differs by more than the tolerance. */
    val outside: Int,
    /** Pixels that differ at all. */
    val changed: Int,
    val total: Int,
    val worstX: Int,
    val worstY: Int,
) {
    override fun toString() =
        "worst channel $worst at ($worstX, $worstY), $changed of $total pixels changed, $outside outside the tolerance"
}

/** A part of a picture where a channel may differ by up to [tolerance]. */
class Near(val bounds: Rect, val tolerance: Int) {
    fun contains(x: Int, y: Int) = x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom
}

private fun allowed(pixel: Int, width: Int, tolerance: Int, near: Near?): Int =
    if (near != null && near.contains(pixel % width, pixel / width)) near.tolerance else tolerance

/**
 * Compares two pictures. A channel may differ by [tolerance], or by the tolerance of [near], before
 * its pixel counts as outside.
 */
fun diff(a: PixelImage, b: PixelImage, tolerance: Int = 0, near: Near? = null): PixelDiff {
    require(a.width == b.width && a.height == b.height) {
        "sizes differ: ${a.width}x${a.height} and ${b.width}x${b.height}"
    }
    var worst = 0
    var worstAt = 0
    var outside = 0
    var changed = 0
    for (pixel in 0 until a.width * a.height) {
        var delta = 0
        for (channel in 0 until 4) {
            val i = pixel * 4 + channel
            delta = max(delta, abs((a.rgba[i].toInt() and 0xff) - (b.rgba[i].toInt() and 0xff)))
        }
        if (delta > 0) changed++
        if (delta > allowed(pixel, a.width, tolerance, near)) outside++
        if (delta > worst) { worst = delta; worstAt = pixel }
    }
    return PixelDiff(worst, outside, changed, a.width * a.height, worstAt % a.width, worstAt / a.width)
}

/** A picture of the differences: grey where both agree, red where they do not. */
fun diffPicture(a: PixelImage, b: PixelImage, tolerance: Int = 0, near: Near? = null): PixelImage {
    val out = ByteArray(a.rgba.size)
    for (pixel in 0 until a.width * a.height) {
        val i = pixel * 4
        val delta = (0 until 4).maxOf { abs((a.rgba[i + it].toInt() and 0xff) - (b.rgba[i + it].toInt() and 0xff)) }
        val grey = (0 until 3).sumOf { a.rgba[i + it].toInt() and 0xff } / 6
        val outside = delta > allowed(pixel, a.width, tolerance, near)
        out[i] = (if (outside) 255 else grey).toByte()
        out[i + 1] = (if (outside) 0 else grey).toByte()
        out[i + 2] = (if (outside) 0 else grey).toByte()
        out[i + 3] = -1
    }
    return PixelImage(a.width, a.height, out)
}
