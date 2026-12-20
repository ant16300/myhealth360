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
