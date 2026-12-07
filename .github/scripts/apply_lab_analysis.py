from pathlib import Path
import re
root = Path(__file__).resolve().parents[2] / 'Health360'
screen_path = root / 'app/src/main/java/ru/health360/app/ai/LabPhotoScreen.kt'
s = screen_path.read_text(encoding='utf-8')

def patch(old, new, label):
    global s
    if new in s: return
    if old not in s: raise SystemExit('Lab analysis patch failed: ' + label)
    s = s.replace(old, new, 1)

patch('import androidx.compose.ui.unit.dp\n', 'import androidx.compose.ui.unit.dp\nimport androidx.compose.ui.text.font.FontWeight\nimport kotlinx.coroutines.launch\nimport ru.health360.app.data.HealthDao\nimport ru.health360.app.data.HealthDocument\n', 'imports')
patch('fun LabPhotoScreen() {', 'fun LabPhotoScreen(dao: HealthDao) {', 'dao parameter')
patch('    val clipboard = LocalClipboardManager.current\n', '''    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<List<LabMarker>>(emptyList()) }
    var saved by remember { mutableStateOf(false) }
''', 'screen state')
patch('            owner = null\n            recognizedText = ""\n', '            owner = null\n            recognizedText = ""\n            parsed = emptyList()\n            saved = false\n', 'reset parse state')
patch('                    recognizedText = result\n                    status = if (result.isBlank())', '                    recognizedText = result\n                    parsed = parseLabMarkers(result)\n                    saved = false\n                    status = if (result.isBlank())', 'parse after OCR')
patch('val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->', 'val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->', 'persistable picker')
patch('            selectedUri = uri\n            owner = null', '''            selectedUri = uri
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            owner = null''', 'persist image permission')
patch('Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth(), enabled = !busy)', 'Button(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy)', 'picker launch')
patch('''            Text("Это только распознавание текста, не медицинское заключение. Не меняйте лечение по результату OCR.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
''', '''            if (parsed.isNotEmpty()) {
                Text("Найденные показатели", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Сравнение выполняется только с диапазонами, которые удалось прочитать на вашем бланке. Проверьте каждую цифру.", style = MaterialTheme.typography.bodySmall)
                parsed.forEachIndexed { index, marker ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(marker.name, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = marker.value, onValueChange = { v -> parsed = parsed.toMutableList().also { it[index] = marker.copy(value = v) } }, label = { Text("Значение") }, modifier = Modifier.weight(1f), singleLine = true)
                                OutlinedTextField(value = marker.unit, onValueChange = { v -> parsed = parsed.toMutableList().also { it[index] = marker.copy(unit = v) } }, label = { Text("Ед.") }, modifier = Modifier.weight(1f), singleLine = true)
                            }
                            OutlinedTextField(value = marker.reference, onValueChange = { v -> parsed = parsed.toMutableList().also { it[index] = marker.copy(reference = v) } }, label = { Text("Референс лаборатории") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            val flag = evaluateLabMarker(marker.value, marker.reference)
                            Text(flag, color = when (flag) { "Ниже референса" -> MaterialTheme.colorScheme.tertiary; "Выше референса" -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.primary }, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            } else {
                Text("Не удалось автоматически выделить строки с числовыми значениями и диапазонами. Распознанный текст выше можно скопировать и проверить вручную.", style = MaterialTheme.typography.bodySmall)
            }
            if (!saved) {
                Button(onClick = {
                    val uri = selectedUri
                    if (uri != null) scope.launch {
                        runCatching {
                            val summary = buildString {
                                append("Владелец: ").append(owner ?: "не подтверждён").append("\\n\\n")
                                append("Распознанный текст:\\n").append(recognizedText)
                                if (parsed.isNotEmpty()) {
                                    append("\\n\\nПроверенные показатели:\\n")
                                    parsed.forEach { append(it.name).append(": ").append(it.value).append(" ").append(it.unit).append("; референс: ").append(it.reference).append("; ").append(evaluateLabMarker(it.value, it.reference)).append("\\n") }
                                }
                            }
                            dao.addDocument(HealthDocument(title = "Анализы — " + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date()), uri = uri.toString(), mimeType = context.contentResolver.getType(uri) ?: "image/*", note = summary))
                            saved = true
                            status = "Анализ сохранён в архив. Исходное фото и распознанный текст сохранены."
                        }.onFailure { status = "Не удалось сохранить в архив: ${it.localizedMessage}" }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Сохранить анализ в архив") }
            } else Text("Сохранено в архив", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            Text("Это предварительное распознавание, не медицинское заключение. Автоматическая оценка не заменяет проверку оригинала и не учитывает возраст, пол, беременность, лекарства и клинический контекст. Не меняйте лечение по этим отметкам.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
''', 'parsed results and archive save')
s += r'''

private data class LabMarker(val name: String, val value: String, val unit: String, val reference: String)

private fun parseLabMarkers(text: String): List<LabMarker> {
    val result = mutableListOf<LabMarker>()
    val number = """[<>≤≥]?\s*-?\d+(?:[,.]\d+)?"""
    val range = """($number)\s*[-–—]\s*($number)"""
    val regex = Regex("""^(.{2,65}?)\s+($number)\s*([A-Za-zА-Яа-яµμ%/³^0-9._-]{0,16})\s+""" + range + """\s*$""", RegexOption.IGNORE_CASE)
    text.lines().forEach { raw ->
        val line = raw.replace(Regex("""\s+"""), " ").trim().trim('|', '│', '¦')
        val match = regex.find(line) ?: return@forEach
        val name = match.groupValues[1].trim().trim(':', '.', '•', '-')
        val value = match.groupValues[2].replace(" ", "")
        val unit = match.groupValues[3].trim()
        val ref = match.groupValues[4].replace(" ", "") + "–" + match.groupValues[5].replace(" ", "")
        if (name.length >= 2 && name.any { it.isLetter() } && result.none { it.name.equals(name, true) }) {
            result += LabMarker(name, value, unit, ref)
        }
    }
    return result
}

private fun evaluateLabMarker(valueText: String, referenceText: String): String {
    fun parse(s: String): Double? = s.replace(',', '.').replace(Regex("""^[<>≤≥=\s]+"""), "").toDoubleOrNull()
    val value = parse(valueText) ?: return "Проверьте значение вручную"
    val match = Regex("""([<>≤≥]?\s*-?\d+(?:[,.]\d+)?)\s*[-–—]\s*([<>≤≥]?\s*-?\d+(?:[,.]\d+)?)""").find(referenceText)
        ?: return "Нет распознанного диапазона"
    val low = parse(match.groupValues[1]) ?: return "Проверьте референс"
    val high = parse(match.groupValues[2]) ?: return "Проверьте референс"
    return when { value < low -> "Ниже референса"; value > high -> "Выше референса"; else -> "В пределах референса" }
}
'''
screen_path.write_text(s, encoding='utf-8')

main_path = root / 'app/src/main/java/ru/health360/app/MainActivity.kt'
main = main_path.read_text(encoding='utf-8')
if '6 -> LabPhotoScreen(dao)' not in main:
    if '6 -> LabPhotoScreen()' not in main: raise SystemExit('Cannot find lab photo route')
    main = main.replace('6 -> LabPhotoScreen()', '6 -> LabPhotoScreen(dao)', 1)
main_path.write_text(main, encoding='utf-8')

gradle_path = root / 'app/build.gradle.kts'
g = gradle_path.read_text(encoding='utf-8')
g = re.sub(r'versionCode\s*=\s*\d+', 'versionCode = 7', g, count=1)
g = re.sub(r'versionName\s*=\s*"[^"]+"', 'versionName = "1.5.0"', g, count=1)
gradle_path.write_text(g, encoding='utf-8')
print('Lab parsing, editable values/reference ranges, archive persistence, and durable document URI integrated; version 1.5.0')
