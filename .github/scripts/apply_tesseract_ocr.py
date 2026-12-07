from pathlib import Path
import re

root = Path(__file__).resolve().parents[2] / "Health360"
app = root / "app"
gradle_path = app / "build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
dep = 'implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")'
if dep not in gradle:
    m = re.search(r"dependencies\s*\{", gradle)
    if not m:
        raise SystemExit("Cannot find app dependencies block for Tesseract")
    gradle = gradle[:m.end()] + "\n    " + dep + gradle[m.end():]
# Tesseract now handles Cyrillic and Latin; remove the heavyweight unused ML Kit OCR runtime.
gradle = gradle.replace('implementation("com.google.mlkit:text-recognition:16.0.1")', "")
gradle = gradle.replace("implementation('com.google.mlkit:text-recognition:16.0.1')", "")
gradle_path.write_text(gradle, encoding="utf-8")

settings = next((p for p in [root / "settings.gradle.kts", root / "settings.gradle"] if p.exists()), None)
if settings is None:
    raise SystemExit("Cannot find Gradle settings file for JitPack")
st = settings.read_text(encoding="utf-8")
if "jitpack.io" not in st:
    m = re.search(r"dependencyResolutionManagement\s*\{[\s\S]*?repositories\s*\{", st)
    if m:
        st = st[:m.end()] + '\n            maven { url = uri("https://jitpack.io") }\n            ' + st[m.end():].lstrip()
    else:
        m = re.search(r"repositories\s*\{", st)
        if not m:
            raise SystemExit("Cannot find dependency repositories in settings")
        st = st[:m.end()] + '\n        maven { url = uri("https://jitpack.io") }\n        ' + st[m.end():].lstrip()
    settings.write_text(st, encoding="utf-8")

manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
if "android.permission.INTERNET" not in manifest:
    manifest = re.sub(r"(<manifest\b[^>]*>)", r'\1\n    <uses-permission android:name="android.permission.INTERNET" />', manifest, count=1)
    manifest_path.write_text(manifest, encoding="utf-8")

source = r'''package ru.health360.app.ai

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun LabPhotoScreen() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var owner by remember { mutableStateOf<String?>(null) }
    var recognizedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Выберите фотографию или скан лабораторного бланка.") }
    var busy by remember { mutableStateOf(false) }
    var askOwner by remember { mutableStateOf(false) }

    fun recognize(uri: Uri) {
        busy = true
        status = "Подготавливаю русскую языковую модель и распознаю текст…"
        Thread {
            var api: TessBaseAPI? = null
            var bitmap: android.graphics.Bitmap? = null
            try {
                val dataDir = File(context.filesDir, "tesseract")
                val tessdataDir = File(dataDir, "tessdata")
                if (!tessdataDir.exists() && !tessdataDir.mkdirs()) {
                    throw IllegalStateException("Не удалось создать каталог языковой модели")
                }
                fun ensureModel(language: String) {
                    val model = File(tessdataDir, language + ".traineddata")
                    if (model.exists() && model.length() >= 1_000_000L) return
                    val connection = URL("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/" + language + ".traineddata").openConnection() as HttpURLConnection
                    connection.connectTimeout = 20000
                    connection.readTimeout = 60000
                    connection.instanceFollowRedirects = true
                    try {
                        connection.connect()
                        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                            throw IllegalStateException("Не удалось загрузить модель " + language + ". HTTP " + connection.responseCode)
                        }
                        val temp = File(tessdataDir, language + ".traineddata.tmp")
                        connection.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                        if (temp.length() < 1_000_000L) throw IllegalStateException("Файл модели " + language + " повреждён")
                        if (model.exists()) model.delete()
                        if (!temp.renameTo(model)) throw IllegalStateException("Не удалось сохранить модель " + language)
                    } finally {
                        connection.disconnect()
                    }
                }
                ensureModel("rus")
                ensureModel("eng")
                val decodedBitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("Не удалось прочитать изображение")
                bitmap = decodedBitmap
                val tess = TessBaseAPI()
                api = tess
                if (!tess.init(dataDir.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
                    throw IllegalStateException("Не удалось запустить русское распознавание")
                }
                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                tess.setImage(decodedBitmap)
                val result = tess.getUTF8Text()?.trim().orEmpty()
                Handler(Looper.getMainLooper()).post {
                    recognizedText = result
                    status = if (result.isBlank()) "Текст не найден. Попробуйте фото без бликов, строго сверху и в хорошем фокусе."
                    else "Распознавание завершено. Обязательно сверьте цифры, запятые, единицы и референсы с оригиналом."
                    busy = false
                }
            } catch (error: Exception) {
                Handler(Looper.getMainLooper()).post {
                    status = "Ошибка: " + (error.localizedMessage ?: "не удалось распознать документ")
                    busy = false
                }
            } finally {
                runCatching { api?.recycle() }
                runCatching { bitmap?.recycle() }
            }
        }.start()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            selectedUri = uri
            owner = null
            recognizedText = ""
            askOwner = true
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Анализы по фото", style = MaterialTheme.typography.headlineSmall)
        Text("Распознавание выполняется на устройстве. Русская языковая модель скачивается один раз при первом использовании и затем хранится в памяти приложения.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
            Text("Выбрать фото анализа")
        }
        if (selectedUri != null) Text("Изображение выбрано", style = MaterialTheme.typography.labelMedium)
        if (owner != null) Text("Принадлежность: " + owner, style = MaterialTheme.typography.titleSmall)
        Text(status, style = MaterialTheme.typography.bodyMedium)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (recognizedText.isNotBlank()) {
            Text("Распознанный текст — проверьте вручную", style = MaterialTheme.typography.titleMedium)
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                Text(recognizedText, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = { clipboard.setText(AnnotatedString(recognizedText)) }, modifier = Modifier.fillMaxWidth()) { Text("Скопировать текст для вкладки «ИИ»") }
            Text("Это только распознавание текста, не медицинское заключение. Не меняйте лечение по результату OCR.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    if (askOwner) {
        AlertDialog(
            onDismissRequest = { askOwner = false },
            title = { Text("Чьи это анализы?") },
            text = { Text("Подтвердите владельца, чтобы не смешивать медицинские данные разных людей.") },
            confirmButton = {
                TextButton(onClick = {
                    owner = "Ваши"
                    askOwner = false
                    selectedUri?.let(::recognize)
                }) { Text("Да, мои") }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = {
                        owner = "Другого человека"
                        askOwner = false
                        selectedUri?.let(::recognize)
                    }) { Text("Нет, чужие") }
                    TextButton(onClick = {
                        owner = "Не подтверждён"
                        askOwner = false
                        selectedUri?.let(::recognize)
                    }) { Text("Не уверен") }
                }
            }
        )
    }
}
'''
out = app / "src/main/java/ru/health360/app/ai/LabPhotoScreen.kt"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(source, encoding="utf-8")
print("Integrated Russian+English on-device Tesseract OCR; model downloads once to app-private storage; ownership confirmation remains; no automatic health-record saving.")
