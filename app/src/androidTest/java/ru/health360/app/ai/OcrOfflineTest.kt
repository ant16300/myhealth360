package ru.health360.app.ai
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

@RunWith(AndroidJUnit4::class)
class OcrOfflineTest {
    @Test fun bundledLanguagesInitializeWithoutDownloads() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(ctx.cacheDir, "ocr-ci")
        try {
            OcrAssets.install(ctx, File(root, "tessdata"))
            val tess = TessBaseAPI()
            val image = Bitmap.createBitmap(1400, 360, Bitmap.Config.ARGB_8888)
            try {
                assertTrue(tess.init(root.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY))
                val canvas = Canvas(image)
                canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; textSize = 62f; typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                }
                canvas.drawText("Глюкоза 5.2", 60f, 100f, paint)
                canvas.drawText("Hemoglobin 145", 60f, 210f, paint)
                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                tess.setImage(image)
                val text = tess.getUTF8Text().orEmpty()
                assertTrue("Russian word missing: $text", text.contains("Глюкоза", ignoreCase = true))
                assertTrue("English word missing: $text", text.contains("Hemoglobin", ignoreCase = true))
                assertTrue("Decimal result missing: $text", text.contains("5.2") || text.contains("5,2"))
                assertTrue("Integer result missing: $text", text.contains("145"))
            } finally { tess.recycle(); image.recycle() }
        } finally { root.deleteRecursively() }
    }
}
