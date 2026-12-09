package ru.health360.app.ai
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

@RunWith(AndroidJUnit4::class)
class OcrOfflineTest {
    @Test fun bundledLanguagesInitializeWithoutDownloads() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(ctx.cacheDir, "ocr-ci")
        try {
            OcrAssets.install(ctx, File(root, "tessdata"))
            val tess = TessBaseAPI()
            try { assertTrue(tess.init(root.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY)) }
            finally { tess.recycle() }
        } finally { root.deleteRecursively() }
    }
}
