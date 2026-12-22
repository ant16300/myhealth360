package ru.health360.app.ai

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** Local presence check only. No payload, URL, identity, or coordinates are retained. */
internal object LabPhotoCodes {
    private const val maxSide = 1600

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    /** True: a code was decoded; false: none found; null: check unavailable. Not a guarantee. */
    fun present(bitmap: Bitmap): Boolean? {
        return try {
            checkInterrupted()
            if (scanRegion(bitmap, 0, 0, bitmap.width, bitmap.height)) return true
            // Overlapping quadrants help with smaller codes on a large laboratory sheet.
            // At most five regions, each bounded to 1600 pixels per side, two orientations.
            if (minOf(bitmap.width, bitmap.height) >= 400) {
                val w = bitmap.width * 3 / 5
                val h = bitmap.height * 3 / 5
                for (y in intArrayOf(0, bitmap.height - h)) {
                    for (x in intArrayOf(0, bitmap.width - w)) {
                        checkInterrupted()
                        if (scanRegion(bitmap, x, y, w, h)) return true
                    }
                }
            }
            checkInterrupted()
            false
        } catch (e: InterruptedException) { throw e }
        catch (_: Exception) { null }
    }

    private fun scanRegion(bitmap: Bitmap, x: Int, y: Int, width: Int, height: Int): Boolean {
        val region = Bitmap.createBitmap(bitmap, x, y, width, height)
        try {
            val scale = minOf(1f, maxSide.toFloat() / maxOf(width, height))
            val w = (width * scale).toInt().coerceAtLeast(1)
            val h = (height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(region, w, h, true)
            try {
                val pixels = IntArray(w * h)
                try {
                    scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                    if (decode(pixels, w, h)) return true
                    checkInterrupted()
                    // RGBLuminanceSource does not support rotation itself. A second
                    // orientation handles vertically placed linear barcodes.
                    val rotated = IntArray(pixels.size)
                    try {
                        for (row in 0 until h) {
                            if (row % 64 == 0) checkInterrupted()
                            for (col in 0 until w) rotated[col * h + (h - 1 - row)] = pixels[row * w + col]
                        }
                        return decode(rotated, h, w)
                    } finally { rotated.fill(0) }
                } finally { pixels.fill(0) }
            } finally { if (scaled !== region) scaled.recycle() }
        } finally { if (region !== bitmap) region.recycle() }
    }

    private fun decode(pixels: IntArray, w: Int, h: Int): Boolean {
        checkInterrupted()
        val reader = MultiFormatReader()
        return try {
            val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
            // Discard the Result; do not read its text or follow any embedded links.
            reader.decode(image, mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.ALSO_INVERTED to true))
            checkInterrupted()
            true
        } catch (_: NotFoundException) {
            checkInterrupted()
            false
        } finally { reader.reset() }
    }
}
