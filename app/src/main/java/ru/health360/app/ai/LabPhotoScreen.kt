package ru.health360.app.ai

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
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
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import ru.health360.app.data.HealthDao
import ru.health360.app.data.HealthDocument
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun LabPhotoScreen(dao: HealthDao) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<List<LabMarker>>(emptyList()) }
    var saved by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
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
            var ocrBitmap: android.graphics.Bitmap? = null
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
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                (context.contentResolver.openInputStream(uri) ?: error("Не удалось прочитать изображение")).use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Некорректное изображение" }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3200) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val decodedBitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: throw IllegalStateException("Не удалось прочитать изображение")
                bitmap = decodedBitmap
                val preparedBitmap = prepareForOcr(decodedBitmap)
                ocrBitmap = preparedBitmap
                val tess = TessBaseAPI()
                api = tess
                if (!tess.init(dataDir.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
                    throw IllegalStateException("Не удалось запустить русское распознавание")
                }
                tess.setVariable("preserve_interword_spaces", "1")
                val modes = listOf(
                    TessBaseAPI.PageSegMode.PSM_AUTO,
                    TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK,
                    TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                )
                val candidates = modes.map { mode ->
                    tess.setPageSegMode(mode)
                    tess.setImage(preparedBitmap)
                    tess.getUTF8Text()?.trim().orEmpty()
                }
                val result = candidates.maxByOrNull { text ->
                    text.length + text.count { it.isDigit() } * 3 + text.count { it.isLetter() }
                }.orEmpty()
                Handler(Looper.getMainLooper()).post {
                    recognizedText = result
                    parsed = parseLabMarkers(result)
                    saved = false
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
                runCatching { ocrBitmap?.recycle() }
                runCatching { bitmap?.recycle() }
            }
        }.start()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            owner = null
            recognizedText = ""
            parsed = emptyList()
            saved = false
            verified = false
            askOwner = true
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Анализы по фото", style = MaterialTheme.typography.headlineSmall)
        Text("Распознавание выполняется на устройстве. Русская языковая модель скачивается один раз при первом использовании и затем хранится в памяти приложения.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy && !saving) {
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
            if (parsed.isNotEmpty()) {
                Text("Найденные показатели", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Сравнение выполняется только с явно указанным числовым диапазоном на бланке. Проверьте каждую цифру.", style = MaterialTheme.typography.bodySmall)
                parsed.forEachIndexed { index, marker ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(marker.name, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = marker.value, enabled = !saved && !saving, onValueChange = { v -> verified = false; parsed = parsed.toMutableList().also { it[index] = marker.copy(value = v) } }, label = { Text("Значение") }, modifier = Modifier.weight(1f), singleLine = true)
                                OutlinedTextField(value = marker.unit, enabled = !saved && !saving, onValueChange = { v -> verified = false; parsed = parsed.toMutableList().also { it[index] = marker.copy(unit = v) } }, label = { Text("Ед.") }, modifier = Modifier.weight(1f), singleLine = true)
                            }
                            OutlinedTextField(value = marker.reference, enabled = !saved && !saving, onValueChange = { v -> verified = false; parsed = parsed.toMutableList().also { it[index] = marker.copy(reference = v) } }, label = { Text("Референс лаборатории") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            val flag = evaluateLabMarker(marker.value, marker.reference)
                            Text(flag, color = when (flag) { "Ниже референса" -> MaterialTheme.colorScheme.tertiary; "Выше референса" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.primary }, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                Text("Не удалось автоматически выделить строки с числовыми значениями и диапазонами. Распознанный текст выше можно скопировать и проверить вручную.", style = MaterialTheme.typography.bodySmall)
            }
            if (!saved) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = verified, onCheckedChange = { verified = it }, enabled = !saving)
                    Text("Я сверил(а) текст и значения с оригиналом", style = MaterialTheme.typography.bodyMedium)
                }
                Button(enabled = verified && owner != null && !saving, onClick = {
                    val uri = selectedUri
                    if (uri != null) scope.launch {
                        saving = true
                        runCatching {
                            val summary = buildString {
                                append("Владелец: ").append(owner ?: "не подтверждён").append("\n\n")
                                append("Распознанный текст:\n").append(recognizedText)
                                if (parsed.isNotEmpty()) {
                                    append("\n\nПроверенные показатели:\n")
                                    parsed.forEach { append(it.name).append(": ").append(it.value).append(" ").append(it.unit).append("; референс: ").append(it.reference).append("; ").append(evaluateLabMarker(it.value, it.reference)).append("\n") }
                                }
                            }
                            dao.addDocument(HealthDocument(title = "Анализы — " + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()), uri = uri.toString(), mimeType = context.contentResolver.getType(uri) ?: "image/*", note = summary))
                            saved = true
                            status = "Анализ сохранён в архив. Сохранены текст и ссылка на исходное фото; не удаляйте оригинал."
                        }.onFailure { status = "Не удалось сохранить в архив: ${it.localizedMessage}" }
                        saving = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить анализ в архив") }
            } else Text("Сохранено в архив", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            Text("Это предварительное распознавание, не медицинское заключение. Автоматическая оценка не заменяет проверку оригинала и не учитывает возраст, пол, беременность, лекарства и клинический контекст. Не меняйте лечение по этим отметкам.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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



private fun prepareForOcr(source: Bitmap): Bitmap {
    val longest = maxOf(source.width, source.height)
    val scale = when {
        longest > 3200 -> 3200f / longest
        longest < 1800 -> minOf(1.5f, 1800f / longest)
        else -> 1f
    }
    val width = (source.width * scale).toInt().coerceAtLeast(1)
    val height = (source.height * scale).toInt().coerceAtLeast(1)
    val resized = if (width != source.width || height != source.height) {
        Bitmap.createScaledBitmap(source, width, height, true)
    } else source
    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val grayscale = ColorMatrix().apply { setSaturation(0f) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(grayscale)
        isFilterBitmap = true
    }
    Canvas(output).drawBitmap(resized, 0f, 0f, paint)
    if (resized !== source) resized.recycle()
    return output
}


private data class LabMarker(val name: String, val value: String, val unit: String, val reference: String)

private fun parseLabMarkers(text: String): List<LabMarker> {
    val result = mutableListOf<LabMarker>()
    val number = """[<>≤≥]?\s*-?\d+(?:[,.]\d+)?"""
    val range = """($number)\s*[-–—]\s*($number)"""
    val regex = Regex("""^(.{2,65}?)\s+($number)\s*([A-Za-zА-Яа-яµμ%/³^0-9._-]{0,16}?)\s*(?:($number)\s*[-–—]\s*($number))?\s*$""", RegexOption.IGNORE_CASE)
    text.lines().forEach { raw ->
        val line = raw.replace(Regex("""\s+"""), " ").trim().trim('|', '│', '¦')
        val match = regex.find(line) ?: return@forEach
        val name = match.groupValues[1].trim().trim(':', '.', '•', '-')
        val value = match.groupValues[2].replace(" ", "")
        val unit = match.groupValues[3].trim()
        val ref = if (match.groupValues[4].isNotBlank() && match.groupValues[5].isNotBlank()) {
            match.groupValues[4].replace(" ", "") + "–" + match.groupValues[5].replace(" ", "")
        } else ""
        if (name.length >= 2 && name.any { it.isLetter() } && result.none { it.name.equals(name, true) }) {
            result += LabMarker(name, value, unit, ref)
        }
    }
    return result
}

internal fun evaluateLabMarker(valueText: String, referenceText: String): String {
    fun parse(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    val value = parse(valueText) ?: return "Проверьте значение вручную"
    val match = Regex("""\s*(-?\d+(?:[,.]\d+)?)\s*[-–—]\s*(-?\d+(?:[,.]\d+)?)\s*""").matchEntire(referenceText)
        ?: return "Нет однозначного числового диапазона"
    val low = parse(match.groupValues[1]) ?: return "Проверьте референс"
    val high = parse(match.groupValues[2]) ?: return "Проверьте референс"
    if (low > high) return "Проверьте референс"
    return when { value < low -> "Ниже референса"; value > high -> "Выше референса"; else -> "В пределах референса" }
}
