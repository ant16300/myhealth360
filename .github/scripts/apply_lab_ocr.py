from pathlib import Path
import re

root = Path(__file__).resolve().parents[2] / "Health360"
main_path = root / "app/src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

def patch(old, new, label):
    global main
    if new in main:
        return
    if old not in main:
        raise SystemExit("Lab photo patch failed: " + label)
    main = main.replace(old, new, 1)

patch("import ru.health360.app.ai.LocalHealthAssistantScreen\n",
      "import ru.health360.app.ai.LocalHealthAssistantScreen\nimport ru.health360.app.ai.LabPhotoScreen\n",
      "screen import")
patch('val labels = listOf("Главная", "Дневник", "Препараты", "Напоминания", "Аналитика", "Архив", "ИИ")',
      'val labels = listOf("Главная", "Дневник", "Препараты", "Напоминания", "Аналитика", "Архив", "Анализы", "ИИ")',
      "navigation label")
patch('val icons = listOf(Icons.Default.Home, Icons.Default.Favorite, Icons.Default.Medication, Icons.Default.Notifications, Icons.Default.Insights, Icons.Default.FolderOpen, Icons.Default.AutoAwesome)',
      'val icons = listOf(Icons.Default.Home, Icons.Default.Favorite, Icons.Default.Medication, Icons.Default.Notifications, Icons.Default.Insights, Icons.Default.FolderOpen, Icons.Default.Description, Icons.Default.AutoAwesome)',
      "navigation icon")
patch("                else -> LocalHealthAssistantScreen(measurements, medicines, reminders, intakes)",
      "                6 -> LabPhotoScreen()\n                else -> LocalHealthAssistantScreen(measurements, medicines, reminders, intakes)",
      "screen routing")
main_path.write_text(main, encoding="utf-8")

gradle_path = root / "app/build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
if "com.google.mlkit:text-recognition" not in gradle:
    match = re.search(r"dependencies\s*\{", gradle)
    if not match:
        raise SystemExit("Could not locate app dependencies block")
    gradle = gradle[:match.end()] + '\n    implementation("com.google.mlkit:text-recognition:16.0.1")' + gradle[match.end():]
gradle_path.write_text(gradle, encoding="utf-8")

source = r'''package ru.health360.app.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

@Composable
fun LabPhotoScreen() {
    val context = LocalContext.current
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var owner by remember { mutableStateOf<String?>(null) }
    var recognizedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Выберите фотографию или скан лабораторного бланка.") }
    var busy by remember { mutableStateOf(false) }
    var askOwner by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            selectedUri = uri
            owner = null
            recognizedText = ""
            askOwner = true
        }
    }

    fun recognize(uri: Uri) {
        busy = true
        status = "Распознаю текст на изображении…"
        try {
            val image = InputImage.fromFilePath(context, uri)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(image)
                .addOnSuccessListener { result ->
                    recognizedText = result.text
                    status = if (result.text.isBlank()) "Не удалось прочитать текст. Попробуйте снять документ ровнее и при хорошем освещении."
                    else "Текст распознан. Сверьте каждую цифру, единицу и референсный интервал с оригиналом."
                    busy = false
                }
                .addOnFailureListener { error ->
                    status = "Ошибка распознавания: ${error.localizedMessage ?: "неизвестная ошибка"}"
                    busy = false
                }
        } catch (error: Exception) {
            status = "Не удалось открыть изображение: ${error.localizedMessage ?: "ошибка"}"
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Анализы по фото", style = MaterialTheme.typography.headlineSmall)
        Text("Загрузите фото или скан лабораторного бланка. Распознавание текста выполняется на устройстве.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
            Text("Выбрать фото анализа")
        }
        if (selectedUri != null) Text("Изображение выбрано", style = MaterialTheme.typography.labelMedium)
        Text(status, style = MaterialTheme.typography.bodyMedium)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (owner != null) Text("Принадлежность: $owner", style = MaterialTheme.typography.titleSmall)
        if (recognizedText.isNotBlank()) {
            Text("Распознанный текст — проверьте вручную", style = MaterialTheme.typography.titleMedium)
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                Text(recognizedText, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Text("Это распознавание текста, а не медицинское заключение. Не меняйте лечение по результату OCR.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }

    if (askOwner) {
        AlertDialog(
            onDismissRequest = { askOwner = false },
            title = { Text("Чьи это анализы?") },
            text = { Text("Это ваши анализы? Ответ нужен, чтобы не смешивать медицинские данные разных людей.") },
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
                        owner = "Владелец не подтверждён"
                        askOwner = false
                        selectedUri?.let(::recognize)
                    }) { Text("Не уверен") }
                }
            }
        )
    }
}
'''
lab_path = root / "app/src/main/java/ru/health360/app/ai/LabPhotoScreen.kt"
lab_path.parent.mkdir(parents=True, exist_ok=True)
lab_path.write_text(source, encoding="utf-8")
print("Lab photo OCR module integrated: on-device text recognition with ownership confirmation; no automatic medical-record saving")
