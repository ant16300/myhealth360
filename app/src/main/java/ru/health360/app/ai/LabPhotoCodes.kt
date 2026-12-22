package ru.health360.app.ai

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.BarcodeFormat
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
            // Five general scans, then nine smaller Data Matrix-only regions if needed.
            if (minOf(bitmap.width, bitmap.height) >= 400) {
                val w = bitmap.width * 3 / 5
                val h = bitmap.height * 3 / 5
                for (y in intArrayOf(0, bitmap.height - h)) {
                    for (x in intArrayOf(0, bitmap.width - w)) {
                        checkInterrupted()
                        if (scanRegion(bitmap, x, y, w, h)) return true
                    }
                }
                // ZXing's Data Matrix detector starts at the center of the image.
                // A code near a sheet corner may be missed even in a large quadrant.
                // Shift the center of the detector using overlapping smaller regions.
                val tileW = bitmap.width * 2 / 5
                val tileH = bitmap.height * 2 / 5
                for (y in intArrayOf(0, (bitmap.height - tileH) / 2, bitmap.height - tileH)) {
                    for (x in intArrayOf(0, (bitmap.width - tileW) / 2, bitmap.width - tileW)) {
                        checkInterrupted()
                        if (scanRegion(bitmap, x, y, tileW, tileH, matrixOnly = true)) return true
                    }
                }
            }
            checkInterrupted()
            false
        } catch (e: InterruptedException) { throw e }
        catch (_: Exception) { null }
    }

    private fun scanRegion(bitmap: Bitmap, x: Int, y: Int, width: Int, height: Int, matrixOnly: Boolean = false): Boolean {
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
                    if (decode(pixels, w, h, matrixOnly)) return true
                    checkInterrupted()
                    // Data Matrix detects rotation itself; avoid an extra pixel copy for these tiles.
                    if (matrixOnly) return false
                    // RGBLuminanceSource does not support rotation itself. A second
                    // orientation handles vertically placed linear barcodes.
                    val rotated = IntArray(pixels.size)
                    try {
                        for (row in 0 until h) {
                            if (row % 64 == 0) checkInterrupted()
                            for (col in 0 until w) rotated[col * h + (h - 1 - row)] = pixels[row * w + col]
                        }
                        return decode(rotated, h, w, false)
                    } finally { rotated.fill(0) }
                } finally { pixels.fill(0) }
            } finally { if (scaled !== region) scaled.recycle() }
        } finally { if (region !== bitmap) region.recycle() }
    }

    private fun decode(pixels: IntArray, w: Int, h: Int, matrixOnly: Boolean): Boolean {
        checkInterrupted()
        val reader = MultiFormatReader()
        return try {
            val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
            // Discard the Result; do not read its text or follow any embedded links.
            val hints = mutableMapOf<DecodeHintType, Any>(
                DecodeHintType.TRY_HARDER to true, DecodeHintType.ALSO_INVERTED to true)
            if (matrixOnly) hints[DecodeHintType.POSSIBLE_FORMATS] = listOf(BarcodeFormat.DATA_MATRIX)
            try {
                reader.decode(image, hints)
            } catch (e: NotFoundException) {
                checkInterrupted()
                if (!matrixOnly) throw e
                // A tightly framed, axis-aligned printed code may be decoded without
                // perspective detection. Use a fresh binarizer, since ALSO_INVERTED
                // can modify the previous matrix. The decoder still validates ECC.
                hints.remove(DecodeHintType.ALSO_INVERTED)
                hints[DecodeHintType.PURE_BARCODE] = true
                reader.decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels))), hints)
            }
            checkInterrupted()
            true
        } catch (_: NotFoundException) {
            checkInterrupted()
            false
        } finally { reader.reset() }
    }
}
