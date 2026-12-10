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
                // A separate synthetic form exercises multiple Russian analytes,
                // decimal commas, units and reference intervals in adjacent columns.
                val form = Bitmap.createBitmap(1800, 620, Bitmap.Config.ARGB_8888)
                try {
                    val table = Canvas(form)
                    table.drawColor(Color.rgb(248, 248, 246))
                    paint.color = Color.rgb(35, 35, 35)
                    paint.textSize = 45f
                    table.drawText("Показатель", 55f, 85f, paint)
                    table.drawText("Результат", 710f, 85f, paint)
                    table.drawText("Референс", 1240f, 85f, paint)
                    table.drawText("Креатинин", 55f, 205f, paint)
                    table.drawText("92 мкмоль/л", 710f, 205f, paint)
                    table.drawText("62-106", 1240f, 205f, paint)
                    table.drawText("Холестерин", 55f, 325f, paint)
                    table.drawText("5,8 ммоль/л", 710f, 325f, paint)
                    table.drawText("3,0-5,2", 1240f, 325f, paint)
                    table.drawText("Гемоглобин", 55f, 445f, paint)
                    table.drawText("154 г/л", 710f, 445f, paint)
                    table.drawText("130-170", 1240f, 445f, paint)
                    tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
                    tess.setImage(form)
                    val tableText = tess.getUTF8Text().orEmpty()
                    val lines = tableText.lines()
                    val expected = listOf("Креатинин" to "92", "Холестерин" to "5,8", "Гемоглобин" to "154")
                    expected.forEach { (name, value) ->
                        assertTrue("Missing analyte/result association: $name $value in $tableText",
                            lines.any { line ->
                                line.contains(name, ignoreCase = true) &&
                                    Regex("(?<![0-9])" + Regex.escape(value) + "(?![0-9])").containsMatchIn(line.replace('.', ','))
                            })
                    }
                } finally { form.recycle() }
            } finally { tess.recycle(); image.recycle() }
        } finally { root.deleteRecursively() }
    }
}
