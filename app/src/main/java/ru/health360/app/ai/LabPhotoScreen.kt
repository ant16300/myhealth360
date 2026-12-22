package ru.health360.app.ai

import android.graphics.BitmapFactory
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.saveable.rememberSaveable
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.health360.app.data.HealthDao
import ru.health360.app.data.HealthDocument
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.health360.app.data.DocumentStore
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

// Limit native OCR to one job, including when a previous screen is being disposed.
private val labOcrMutex = Mutex()

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun LabPhotoScreen(dao: HealthDao) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<List<LabMarker>>(emptyList()) }
    var saved by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var owner by remember { mutableStateOf<String?>(null) }
    var recognizedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Выберите фотографию или скан лабораторного бланка.") }
    var busy by remember { mutableStateOf(false) }
    var reviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var reviewedFile by remember { mutableStateOf<File?>(null) }
    var privacyWarning by remember { mutableStateOf(false) }
    var askOwner by remember { mutableStateOf(false) }
    var pendingCamera by rememberSaveable { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            reviewedFile?.delete()
        }
    }
    LaunchedEffect(Unit) {
        val pending = pendingCamera
        withContext(Dispatchers.IO) {
            LabPhotoPrivacy.prune(context)
            LabCameraCapture.prune(context, pending)
        }
    }
    val documents by dao.documents().collectAsStateWithLifecycle(emptyList())
    var manualOpen by remember { mutableStateOf(false) }
    var manualEditing by remember { mutableStateOf<HealthDocument?>(null) }

    fun recognize(file: File) {
        if (busy) return
        busy = true
        status = "Распознаю текст на устройстве…"
        scope.launch {
            var keepReviewedFile = false
            try {
                val result = withContext(Dispatchers.IO) {
                    labOcrMutex.withLock {
                        currentCoroutineContext().ensureActive()
                        var api: TessBaseAPI? = null
                        var bitmap: Bitmap? = null
                        var ocrBitmap: Bitmap? = null
                        try {
                            val dataDir = File(context.filesDir, "tesseract")
                            val tessdataDir = File(dataDir, "tessdata")
                            OcrAssets.install(context.applicationContext, tessdataDir)
                            currentCoroutineContext().ensureActive()
                            val oriented = BitmapFactory.decodeFile(file.absolutePath)
                                ?: error("Не удалось прочитать проверенное фото")
                            bitmap = oriented
                            val preparedBitmap = prepareForOcr(oriented)
                            ocrBitmap = preparedBitmap
                            val tess = TessBaseAPI()
                            api = tess
                            check(tess.init(dataDir.absolutePath, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY))
                            tess.setVariable("preserve_interword_spaces", "1")
                            val modes = listOf(
                                TessBaseAPI.PageSegMode.PSM_AUTO,
                                TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK,
                                TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                            )
                            val candidates = modes.map { mode ->
                                // A native call cannot be interrupted safely. Stop at the next
                                // boundary and never publish results to a disposed screen.
                                currentCoroutineContext().ensureActive()
                                tess.setPageSegMode(mode)
                                tess.setImage(preparedBitmap)
                                tess.getUTF8Text()?.trim().orEmpty()
                            }
                            currentCoroutineContext().ensureActive()
                            LabPhotoPrivacy.selectOcrText(candidates)
                        } finally {
                            runCatching { api?.recycle() }
                            runCatching { ocrBitmap?.recycle() }
                            runCatching { bitmap?.recycle() }
                        }
                    }
                }
                privacyWarning = result.privacyWarning
                recognizedText = result.text
                parsed = if (privacyWarning) emptyList() else parseLabMarkers(result.text)
                saved = false
                keepReviewedFile = !privacyWarning && result.text.isNotBlank()
                status = if (privacyWarning) "В тексте возможны лишние персональные данные. Обрежьте фото иначе или введите результаты вручную. Ничего не сохранено." else if (result.text.isBlank()) "Текст не найден. Попробуйте фото без бликов, строго сверху и в хорошем фокусе."
                    else "Распознавание завершено. Обязательно сверьте цифры, запятые, единицы и референсы с оригиналом."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Не удалось распознать документ. Выберите другое фото или введите результаты вручную."
            } finally {
                // A failed, empty or rejected OCR result cannot be saved.
                // Do not retain its temporary medical image until the screen is closed.
                if (!keepReviewedFile) {
                    file.delete()
                    if (reviewedFile == file) reviewedFile = null
                }
                busy = false
            }
        }
    }

    // Both acquisition paths use identical orientation, crop, privacy and OCR checks.
    fun loadPhoto(uri: Uri, rawCapture: String? = null) {
        owner = null
        recognizedText = ""
        parsed = emptyList()
        saved = false
        verified = false
        privacyWarning = false
        reviewedFile?.delete()
        reviewedFile = null
        busy = true
        // Enter the cleanup block before the first dispatcher switch.
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            var decoded: Bitmap? = null
            try {
                withContext(Dispatchers.IO) { decoded = LabPhotoPrivacy.decode(context, uri) }
                reviewBitmap = requireNotNull(decoded)
                decoded = null // ownership transferred to the preview
                status = "Проверьте фото перед распознаванием."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Не удалось открыть фото. Выберите другое или введите вручную." }
            finally {
                decoded?.recycle()
                rawCapture?.let {
                    val removed = runCatching { LabCameraCapture.release(context, it) }.isSuccess
                    if (!removed) status = "Не удалось удалить временный снимок. Очистка будет повторена."
                }
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadPhoto(uri)
    }
    val captureContract = remember {
        object : ActivityResultContracts.TakePicture() {
            override fun createIntent(context: Context, input: Uri): Intent =
                super.createIntent(context, input).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    clipData = ClipData.newRawUri("Фото анализа", input)
                }
        }
    }
    val camera = rememberLauncherForActivityResult(captureContract) { success ->
        val token = pendingCamera
        pendingCamera = null
        if (token != null) {
            if (success) {
                try { loadPhoto(LabCameraCapture.readUri(context, token), rawCapture = token) }
                catch (_: Exception) {
                    runCatching { LabCameraCapture.release(context, token) }
                    status = "Не удалось получить снимок. Попробуйте ещё раз или выберите фото."
                }
            } else {
                runCatching { LabCameraCapture.release(context, token) }
                status = "Съёмка отменена. Можно выбрать фото или ввести анализ вручную."
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Анализы", style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = { manualEditing = null; manualOpen = true }, modifier = Modifier.fillMaxWidth(), enabled = !busy && !saving) {
            Text("Ввести вручную")
        }
        val manualEntries = documents.filter { it.mimeType == DocumentStore.manualLabMime }
        if (manualEntries.isNotEmpty()) {
            Text("Введённые вручную", style = MaterialTheme.typography.titleMedium)
            manualEntries.forEach { entry ->
                OutlinedButton(onClick = { manualEditing = entry; manualOpen = true },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy && !saving) {
                    Text(entry.title)
                }
            }
        }
        Text("Распознавание по фото", style = MaterialTheme.typography.titleMedium)
        Text("Один медицинский документ в кадре. Уберите посторонние документы и личные данные. Снимайте при хорошем освещении, без бликов; текст должен быть чётким и полностью видимым.", style = MaterialTheme.typography.bodySmall)
        Text("Распознавание выполняется на устройстве. Русская и английская языковые модели уже входят в приложение. Интернет не нужен.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy && !saving && pendingCamera == null) {
            Text("Выбрать фото анализа")
        }
        OutlinedButton(onClick = {
            try {
                val capture = LabCameraCapture.create(context)
                pendingCamera = capture.token
                camera.launch(capture.uri)
            } catch (_: Exception) {
                pendingCamera?.let { runCatching { LabCameraCapture.release(context, it) } }
                pendingCamera = null
                status = "Камера недоступна. Выберите готовое фото или введите анализ вручную."
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = !busy && !saving && pendingCamera == null) {
            Text("Сфотографировать анализ")
        }
        Text("Для съёмки открывается установленное приложение камеры. Снимок будет проверен перед распознаванием.", style = MaterialTheme.typography.bodySmall)
        if (reviewedFile != null) Text("Проверенная копия фото", style = MaterialTheme.typography.labelMedium)
        if (owner != null) Text("Принадлежность: " + owner, style = MaterialTheme.typography.titleSmall)
        Text(status, style = MaterialTheme.typography.bodyMedium)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (recognizedText.isNotBlank()) {
            Text("Распознанный текст — проверьте вручную", style = MaterialTheme.typography.titleMedium)
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                Text(recognizedText, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = { clipboard.setText(AnnotatedString(recognizedText)) }, modifier = Modifier.fillMaxWidth()) { Text("Скопировать распознанный текст") }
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
                    val file = reviewedFile
                    if (file != null && !privacyWarning) scope.launch {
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
                            DocumentStore.addReviewedLab(context, dao, file, title = "Анализы — " + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()), note = summary)
                            file.delete(); reviewedFile = null
                            saved = true
                            status = "Анализ сохранён в архив. Сохранены проверенные результаты и обрезанная копия фото без исходных метаданных."
                        }.onFailure { status = "Не удалось сохранить в архив: ${it.localizedMessage}" }
                        saving = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить анализ в архив") }
            } else Text("Сохранено в архив", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            Text("Это предварительное распознавание, не медицинское заключение. Автоматическая оценка не заменяет проверку оригинала и не учитывает возраст, пол, беременность, лекарства и клинический контекст. Не меняйте лечение по этим отметкам.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    if (manualOpen) {
        key(manualEditing?.id) {
            var title by remember { mutableStateOf(manualEditing?.title.orEmpty()) }
            var results by remember { mutableStateOf(manualEditing?.note.orEmpty()) }
            var error by remember { mutableStateOf(false) }
            var discardRequested by remember { mutableStateOf(false) }
            fun requestDismiss() {
                if (saving) return
                val changed = title != manualEditing?.title.orEmpty() || results != manualEditing?.note.orEmpty()
                if (changed) discardRequested = true else manualOpen = false
            }
            // Use the same safe full-screen layout as measurement entry. A small
            // AlertDialog can lose its action row behind the IME on older phones.
            androidx.compose.ui.window.Dialog(
                onDismissRequest = ::requestDismiss,
                properties = androidx.compose.ui.window.DialogProperties(
                    usePlatformDefaultWidth = false, dismissOnClickOutside = false,
                    decorFitsSystemWindows = false)
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val safeInsets = WindowInsets.safeDrawing.union(WindowInsets.ime)
                        .union(WindowInsets(bottom = 56.dp))
                    Column(Modifier.fillMaxSize().windowInsetsPadding(safeInsets)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !saving, onClick = ::requestDismiss) { Text("Отмена") }
                        Text(if (manualEditing == null) "Ввести анализ вручную" else "Изменить анализ",
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Введите название, дату и результаты по лабораторному бланку. Фото не требуется.")
                            OutlinedTextField(title, { title = it.take(1024) }, enabled = !saving,
                                label = { Text("Название анализа") }, modifier = Modifier.fillMaxWidth()
                                    .semantics { testTagsAsResourceId = true }.testTag("manual-lab-title"))
                            OutlinedTextField(results, { results = it.take(100_000) }, enabled = !saving,
                                label = { Text("Дата, показатели, значения, единицы и референсы") },
                                minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth()
                                    .semantics { testTagsAsResourceId = true }.testTag("manual-lab-results"))
                            if (error) Text("Не удалось сохранить анализ. Введённые данные не потеряны.",
                                color = MaterialTheme.colorScheme.error)
                        }
                        Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !saving && title.isNotBlank() && results.isNotBlank(), onClick = {
                                if (saving || title.isBlank() || results.isBlank()) return@Button
                                saving = true
                                error = false
                                val previous = manualEditing
                                scope.launch {
                                    try {
                                        DocumentStore.saveManualLab(context, dao, previous, title, results)
                                        manualOpen = false
                                        status = "Анализ сохранён в архив."
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (_: Exception) { error = true }
                                    finally { saving = false }
                                }
                            }) { Text("Сохранить") }
                    }
                }
            }
            if (discardRequested) {
                AlertDialog(
                    onDismissRequest = { discardRequested = false },
                    title = { Text("Отменить ввод анализа?") },
                    text = { Text("Несохранённые изменения будут потеряны.") },
                    confirmButton = {
                        TextButton(onClick = { discardRequested = false; manualOpen = false }) {
                            Text("Не сохранять")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { discardRequested = false }) { Text("Продолжить ввод") }
                    }
                )
            }
        }
    }

    reviewBitmap?.let { bitmap ->
        LabPhotoReview(bitmap,onApprove={file->
            reviewBitmap=null
            reviewedFile=file
            askOwner=true
        },onManual={
            reviewBitmap=null
            manualEditing=null
            manualOpen=true
        },onCancel={
            reviewBitmap=null
            status="Выберите другое фото или введите вручную."
        })
    }

    if (askOwner) {
        AlertDialog(
            onDismissRequest = { askOwner = false; reviewedFile?.delete(); reviewedFile = null },
            title = { Text("Чьи это анализы?") },
            text = { Text("Подтвердите владельца, чтобы не смешивать медицинские данные разных людей.") },
            confirmButton = {
                TextButton(onClick = {
                    owner = "Ваши"
                    askOwner = false
                    reviewedFile?.let(::recognize)
                }) { Text("Да, мои") }
            },
            dismissButton = {
                Column {
                    TextButton(onClick = {
                        askOwner = false
                        reviewedFile?.delete(); reviewedFile = null
                        status = "Этот дневник предназначен для ваших данных. Выберите свой анализ или введите результаты вручную."
                    }) { Text("Нет, чужие") }
                    TextButton(onClick = {
                        askOwner = false
                        reviewedFile?.delete(); reviewedFile = null
                        status = "Уточните принадлежность документа или введите результаты вручную."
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


internal data class LabMarker(val name: String, val value: String, val unit: String, val reference: String)

internal fun parseLabMarkers(text: String): List<LabMarker> {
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
