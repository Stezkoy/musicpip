package com.musicpip.app.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import kotlin.math.max

object BitmapUtils {

    fun drawableToBitmap(drawable: Drawable): Bitmap {
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 256
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 256
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        return bitmap
    }

    fun scaleDown(source: Bitmap, maxSize: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxSize || largest == 0) return source
        val scale = maxSize.toFloat() / largest.toFloat()
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    /**
     * A box blur with prefix sums: O(width * height) per pass regardless of
     * radius. A larger intermediate bitmap keeps low-strength values subtle
     * instead of turning into giant blobs after upscaling.
     */
    fun blur(
        source: Bitmap,
        targetSize: Int = 768,
        radius: Int = 10,
        passes: Int = 3
    ): Bitmap {
        val size = targetSize.coerceIn(8, 1024)
        val scaled = Bitmap.createScaledBitmap(source, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        if (scaled !== source) {
            scaled.recycle()
        }

        var current = pixels
        repeat(passes.coerceAtLeast(1)) {
            current = boxBlur(current, size, size, radius.coerceIn(1, 256))
        }

        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        output.setPixels(current, 0, size, 0, 0, size, size)
        return output
    }

    private fun boxBlur(source: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val horizontal = IntArray(source.size)
        val aPrefix = IntArray(width + 1)
        val rPrefix = IntArray(width + 1)
        val gPrefix = IntArray(width + 1)
        val bPrefix = IntArray(width + 1)

        for (y in 0 until height) {
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            val rowOffset = y * width
            for (x in 0 until width) {
                val color = source[rowOffset + x]
                sumA += (color ushr 24) and 0xFF
                sumR += (color shr 16) and 0xFF
                sumG += (color shr 8) and 0xFF
                sumB += color and 0xFF
                aPrefix[x + 1] = sumA
                rPrefix[x + 1] = sumR
                gPrefix[x + 1] = sumG
                bPrefix[x + 1] = sumB
            }
            for (x in 0 until width) {
                val left = (x - radius).coerceAtLeast(0)
                val right = (x + radius).coerceAtMost(width - 1)
                val count = right - left + 1
                val a = (aPrefix[right + 1] - aPrefix[left]) / count
                val r = (rPrefix[right + 1] - rPrefix[left]) / count
                val g = (gPrefix[right + 1] - gPrefix[left]) / count
                val b = (bPrefix[right + 1] - bPrefix[left]) / count
                horizontal[rowOffset + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val output = IntArray(source.size)
        val aColPrefix = IntArray(height + 1)
        val rColPrefix = IntArray(height + 1)
        val gColPrefix = IntArray(height + 1)
        val bColPrefix = IntArray(height + 1)

        for (x in 0 until width) {
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (y in 0 until height) {
                val color = horizontal[y * width + x]
                sumA += (color ushr 24) and 0xFF
                sumR += (color shr 16) and 0xFF
                sumG += (color shr 8) and 0xFF
                sumB += color and 0xFF
                aColPrefix[y + 1] = sumA
                rColPrefix[y + 1] = sumR
                gColPrefix[y + 1] = sumG
                bColPrefix[y + 1] = sumB
            }
            for (y in 0 until height) {
                val top = (y - radius).coerceAtLeast(0)
                val bottom = (y + radius).coerceAtMost(height - 1)
                val count = bottom - top + 1
                val a = (aColPrefix[bottom + 1] - aColPrefix[top]) / count
                val r = (rColPrefix[bottom + 1] - rColPrefix[top]) / count
                val g = (gColPrefix[bottom + 1] - gColPrefix[top]) / count
                val b = (bColPrefix[bottom + 1] - bColPrefix[top]) / count
                output[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return output
    }
}
