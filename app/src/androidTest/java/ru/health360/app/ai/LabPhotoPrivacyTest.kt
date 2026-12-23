package ru.health360.app.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LabPhotoPrivacyTest {
    @Test fun diaryEraseClearsOnlyOwnedMedicalTemporaryFiles() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val root = java.io.File(ctx.cacheDir, "synthetic-erase-test-" + java.util.UUID.randomUUID())
        assertTrue(root.mkdirs())
        try {
            val owned = listOf("reports/report.pdf", "lab-preview/lab-test.jpg",
                "restore-12345678-1234-1234-1234-123456789abc/data.bin", "backup-candidate-test.tmp", "lab-camera/capture-test.jpg")
            val unrelated = listOf("other-cache/data.bin", "restore-unrelated/data.bin", "backup-candidate-user.pdf")
            for (name in owned + unrelated) {
                val file = java.io.File(root, name)
                file.parentFile?.mkdirs()
                file.writeText("synthetic")
            }
            assertTrue(ru.health360.app.data.DiaryTemporaryFiles.clear(root))
            owned.forEach { assertFalse(java.io.File(root, it).exists()) }
            unrelated.forEach { assertTrue(java.io.File(root, it).isFile) }
            assertTrue(ru.health360.app.data.DiaryTemporaryFiles.clear(root))
        } finally { root.deleteRecursively() }
    }

    @Test fun privacyWarningFromAnyOcrPassBlocksAllRecognizedText() {
        val safe = "Глюкоза 5,1 ммоль/л 3,9–6,1"
        val longer = "$safe\nХолестерин 4,2 ммоль/л 3,0–5,0"
        for (sensitive in listOf("Ф.И.О.: ТЕСТ", "Ф. И. О. ТЕСТ", "ФИО: ТЕСТ",
            "Паспорт 0000 000000", "example@example.invalid",
            "Дата рождения: 01.01.2000", "Место жительства: ТЕСТ", "Номер карты: ТЕСТ")) {
            assertTrue(sensitive, LabPhotoPrivacy.sensitiveText(sensitive))
            for (passes in listOf(listOf(longer, sensitive), listOf(sensitive, longer))) {
                val selected = LabPhotoPrivacy.selectOcrText(passes)
                assertTrue(selected.privacyWarning)
                assertEquals("", selected.text)
            }
        }
        assertFalse(LabPhotoPrivacy.sensitiveText("Фиолетовый показатель"))
        assertFalse(LabPhotoPrivacy.sensitiveText("Дата исследования: 01.01.2000"))
        assertFalse(LabPhotoPrivacy.sensitiveText("Дата забора материала: 01.01.2000"))
        val selected = LabPhotoPrivacy.selectOcrText(listOf(safe, longer))
        assertFalse(selected.privacyWarning)
        assertEquals(longer, selected.text)
        assertEquals("", LabPhotoPrivacy.selectOcrText(emptyList()).text)
    }

    @Test fun faceFindingBlocksProcessingAndUnavailableCheckIsExplicit() {
        val base = LabPhotoPrivacy.Quality(listOf("Synthetic quality warning"), false)
        val blocked = LabPhotoPrivacy.applyFaceFinding(base, true)
        assertTrue(blocked.unusable)
        assertTrue(blocked.warnings.any { it.contains("лицо") })
        val unavailable = LabPhotoPrivacy.applyFaceFinding(base, null)
        assertFalse(unavailable.unusable)
        assertTrue(unavailable.warnings.any { it.contains("недоступна") })
        assertEquals(base, LabPhotoPrivacy.applyFaceFinding(base, false))
        val unusable = LabPhotoPrivacy.Quality(listOf("Unusable synthetic image"), true)
        assertEquals(unusable, LabPhotoPrivacy.applyFaceFinding(unusable, false))
    }

    @Test fun barcodePresenceBlocksProcessingAndDoesNotInventResults() {
        val base = LabPhotoPrivacy.Quality(emptyList(), false)
        assertTrue(LabPhotoPrivacy.applyCodeFinding(base, true).unusable)
        assertEquals(base, LabPhotoPrivacy.applyCodeFinding(base, false))
        val unknown = LabPhotoPrivacy.applyCodeFinding(base, null)
        assertFalse(unknown.unusable)
        assertTrue(unknown.warnings.any { it.contains("недоступна") })
    }

    @Test fun detectsSyntheticQrDataMatrixAndRotatedLinearCodeLocally() {
        val page = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 42f }
        try {
            page.eraseColor(Color.WHITE)
            val canvas = Canvas(page)
            for (i in 1..18) canvas.drawText("TEST 123.4   10 - 140", 90f, 60f * i, paint)
            assertFalse("Text-only page must not be blocked as a code", LabPhotoCodes.present(page) != false)
            for (format in listOf(com.google.zxing.BarcodeFormat.QR_CODE,
                com.google.zxing.BarcodeFormat.DATA_MATRIX, com.google.zxing.BarcodeFormat.CODE_128)) {
                val matrix = com.google.zxing.MultiFormatWriter().encode("SYNTHETIC-12345", format, 280, 280)
                val code = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
                try {
                    for (y in 0 until matrix.height) for (x in 0 until matrix.width)
                        code.setPixel(x, y, if (matrix.get(x,y)) Color.BLACK else Color.WHITE)
                    canvas.drawRect(0f, 1120f, 1200f, 1600f, Paint().apply { color = Color.WHITE })
                    canvas.save()
                    canvas.translate(860f, 1160f)
                    if (format == com.google.zxing.BarcodeFormat.CODE_128) {
                        canvas.translate(code.height.toFloat(), 0f)
                        canvas.rotate(90f)
                    }
                    canvas.drawBitmap(code, 0f, 0f, null)
                    canvas.restore()
                    assertEquals("Synthetic format must be detected: $format", true, LabPhotoCodes.present(page))
                    val reviewed = LabPhotoPrivacy.reviewQuality(page)
                    assertTrue("Detected code must block OCR", reviewed.unusable)
                    val crop = LabPhotoPrivacy.crop(page, 0f, 0f, 1f, .68f)
                    try { assertEquals(false, LabPhotoCodes.present(crop)) }
                    finally { crop.recycle() }
                } finally { code.recycle() }
            }
        } finally { page.recycle() }
    }

    @Test fun cameraCaptureUsesIsolatedProviderAndCleansTemporaryOriginal() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val unrelated = java.io.File.createTempFile("not-camera-", ".tmp", ctx.cacheDir)
        val pending = LabCameraCapture.create(ctx)
        val expired = LabCameraCapture.create(ctx)
        val source = Bitmap.createBitmap(800, 1200, Bitmap.Config.ARGB_8888)
        try {
            assertEquals(ctx.packageName + ".labcamera", pending.uri.authority)
            assertFalse("Empty capture must not reach photo review",
                runCatching { LabCameraCapture.readUri(ctx, pending.token) }.isSuccess)
            assertFalse("Provider must not expose other cache files",
                runCatching { androidx.core.content.FileProvider.getUriForFile(ctx, pending.uri.authority!!, unrelated) }.isSuccess)
            assertFalse(runCatching { LabCameraCapture.readUri(ctx, "../" + unrelated.name) }.isSuccess)
            source.eraseColor(Color.WHITE)
            val canvas = Canvas(source)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 36f }
            for (i in 1..18) canvas.drawText("TEST 123.4", 40f, 60f * i, paint)
            requireNotNull(ctx.contentResolver.openOutputStream(pending.uri)).use {
                assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, it))
            }
            val decoded = LabPhotoPrivacy.decode(ctx, LabCameraCapture.readUri(ctx, pending.token))
            try { assertFalse(LabPhotoPrivacy.assess(decoded).unusable) }
            finally { decoded.recycle() }
            val root = java.io.File(ctx.cacheDir, "lab-camera")
            val stale = java.io.File(root, expired.token)
            val active = java.io.File(root, pending.token)
            val old = System.currentTimeMillis() - 48 * 60 * 60_000L
            assertTrue(stale.setLastModified(old))
            assertTrue(active.setLastModified(old))
            LabCameraCapture.prune(ctx, pending.token)
            assertFalse(stale.exists())
            assertTrue(active.exists())
            LabCameraCapture.release(ctx, pending.token)
            assertFalse(active.exists())
            LabCameraCapture.release(ctx, pending.token)
            assertFalse(runCatching { LabCameraCapture.readUri(ctx, pending.token) }.isSuccess)
            assertTrue(unrelated.isFile)
        } finally {
            source.recycle()
            runCatching { LabCameraCapture.release(ctx, pending.token) }
            runCatching { LabCameraCapture.release(ctx, expired.token) }
            unrelated.delete()
        }
    }

    @Test fun separatedDocumentRegionsBlockReviewUntilCropped() {
        val page = Bitmap.createBitmap(1440,1200,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        val paint = Paint().apply { color = Color.rgb(240,240,240) }
        fun sheet(left: Int, top: Int, width: Int, height: Int) {
            paint.color = Color.rgb(240,240,240)
            canvas.drawRect(left.toFloat(),top.toFloat(),(left+width).toFloat(),(top+height).toFloat(),paint)
            paint.color = Color.rgb(40,40,40)
            for (y in top+height/6 until top+height*5/6 step 56)
                canvas.drawRect((left+width/7).toFloat(),y.toFloat(),(left+width*6/7).toFloat(),(y+8).toFloat(),paint)
        }
        try {
            page.eraseColor(Color.rgb(55,55,55))
            sheet(80,80,540,1000)
            sheet(760,80,560,1000)
            val both = LabPhotoPrivacy.assess(page)
            assertTrue(both.unusable)
            assertTrue(both.warnings.any { it.contains("несколько документов") })
            assertTrue(LabPhotoPrivacy.reviewQuality(page).unusable)
            val cropped = LabPhotoPrivacy.crop(page,.04f,.04f,.45f,.94f)
            try {
                assertFalse(LabPhotoPrivacy.assess(cropped).unusable)
                assertFalse(LabPhotoPrivacy.assess(cropped).warnings.any { it.contains("несколько документов") })
            } finally { cropped.recycle() }
        } finally { page.recycle() }
    }

    @Test fun actualGpsExifAndCameraOrientationAreRemovedFromReviewCopy() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val pending = LabCameraCapture.create(ctx)
        val original = java.io.File(ctx.cacheDir, "lab-camera/${pending.token}")
        val source = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(Color.WHITE)
            val canvas = Canvas(source)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 36f }
            for (i in 1..12) canvas.drawText("SYNTHETIC TEST 5.1", 60f, i * 58f, paint)
            original.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            ExifInterface(original.absolutePath).apply {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "1/1,2/1,3/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "4/1,5/1,6/1")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
                setAttribute(ExifInterface.TAG_MAKE, "SYNTHETIC CAMERA")
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:01:01 00:00:00")
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val before = original.readBytes()
            assertNotNull(ExifInterface(original.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            val decoded = LabPhotoPrivacy.decode(ctx, LabCameraCapture.readUri(ctx, pending.token))
            try {
                assertEquals(800, decoded.width)
                assertEquals(1200, decoded.height)
                val clean = LabPhotoPrivacy.sanitized(ctx, decoded)
                try {
                    val exif = ExifInterface(clean.absolutePath)
                    for (tag in listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                        ExifInterface.TAG_MAKE, ExifInterface.TAG_DATETIME_ORIGINAL)) {
                        assertNull("Private metadata survived: $tag", exif.getAttribute(tag))
                    }
                    // Re-encoded JPEG need not have an EXIF orientation tag at all.
                    // Undefined (0) and normal (1) both mean no rotation is required.
                    val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
                    assertTrue("Sanitized JPEG still requests an orientation transform",
                        orientation == ExifInterface.ORIENTATION_UNDEFINED || orientation == ExifInterface.ORIENTATION_NORMAL)
                    val image = requireNotNull(android.graphics.BitmapFactory.decodeFile(clean.absolutePath))
                    try { assertEquals(800, image.width); assertEquals(1200, image.height) }
                    finally { image.recycle() }
                    assertArrayEquals("Review must not rewrite source JPEG", before, original.readBytes())
                } finally { assertTrue(clean.delete()) }
            } finally { decoded.recycle() }
            LabCameraCapture.release(ctx, pending.token)
            assertFalse("Unreviewed camera original survived cleanup", original.exists())
        } finally {
            source.recycle()
            LabCameraCapture.release(ctx, pending.token)
        }
    }

    @Test fun qualityChecksAndMetadataFreeCrop() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Bitmap.createBitmap(1200,1600,Bitmap.Config.ARGB_8888)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=42f}
        try {
            source.eraseColor(Color.BLACK)
            assertTrue(LabPhotoPrivacy.assess(source).unusable)
            source.eraseColor(Color.WHITE)
            assertTrue(LabPhotoPrivacy.assess(source).unusable)
            val canvas=Canvas(source)
            for(i in 1..24)canvas.drawText("TEST 123.4   10 - 140",90f,60f*i,paint)
            assertFalse(LabPhotoPrivacy.assess(source).unusable)
            assertFalse("Synthetic text-only page should remain usable", LabPhotoPrivacy.reviewQuality(source).unusable)
            val oddWidth = Bitmap.createBitmap(source, 0, 0, 1199, 1600)
            try {
                assertFalse("Odd-width synthetic document should remain usable", LabPhotoPrivacy.reviewQuality(oddWidth).unusable)
            } finally { oddWidth.recycle() }
            val crop=LabPhotoPrivacy.crop(source,.1f,.1f,.9f,.9f)
            try {
                assertEquals(960,crop.width)
                assertEquals(1280,crop.height)
                val file=LabPhotoPrivacy.sanitized(ctx,crop)
                try {
                    val exif=ExifInterface(file.absolutePath)
                    assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
                    assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
                    assertNull(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                } finally {file.delete()}
            } finally {crop.recycle()}
        } finally {source.recycle()}
        assertTrue(LabPhotoPrivacy.sensitiveText("Паспорт 0000 000000"))
        assertTrue(LabPhotoPrivacy.sensitiveText("example@example.invalid"))
        assertFalse(LabPhotoPrivacy.sensitiveText("Глюкоза 5,1 ммоль/л 3,9–6,1"))
    }
}
