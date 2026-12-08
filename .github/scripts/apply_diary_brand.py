from pathlib import Path
import re

root = Path(__file__).resolve().parents[2] / "Health360"
app = root / "app"
main_path = app / "src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

def once(old, new, label):
    global main
    if new in main:
        return
    if old not in main:
        raise SystemExit("Cannot apply diary/branding patch: " + label)
    main = main.replace(old, new, 1)

# Remove 360 from every user-visible brand string while keeping the package/database IDs intact.
main = main.replace("МОЁ ЗДОРОВЬЕ 360", "МОЁ ЗДОРОВЬЕ")
main = main.replace("«Здоровье 360»", "«Моё здоровье»")
main = main.replace("ЗДОРОВЬЕ 360 · ИИ", "МОЁ ЗДОРОВЬЕ · ИИ")

# A single quick action records blood pressure and pulse with the same timestamp.
once(
    "0 -> HomeScreen(measurements, medicines.count { it.active }, reminders, onOpenDiary = { tab = 1 }, onOpenReminders = { tab = 3 })",
    """0 -> HomeScreen(measurements, medicines.count { it.active }, reminders, onOpenDiary = { tab = 1 }, onOpenReminders = { tab = 3 }, onSavePressurePulse = { pressure, pulse -> scope.launch { dao.addMeasurement(pressure); dao.addMeasurement(pulse) } })""",
    "home quick-save callback"
)
once(
    "1 -> MeasurementsScreen(measurements, onAdd = { item -> scope.launch { dao.addMeasurement(item) } }, onDelete = { item -> scope.launch { dao.deleteMeasurement(item) } })",
    """1 -> MeasurementsScreen(measurements, onAdd = { item -> scope.launch { dao.addMeasurement(item) } }, onSavePressurePulse = { pressure, pulse -> scope.launch { dao.addMeasurement(pressure); dao.addMeasurement(pulse) } }, onDelete = { item -> scope.launch { dao.deleteMeasurement(item) } })""",
    "diary quick-save callback"
)
once(
    "@Composable private fun HomeScreen(data: List<Measurement>, meds: Int, reminders: List<Reminder>, onOpenDiary: () -> Unit, onOpenReminders: () -> Unit) {",
    """@Composable private fun HomeScreen(data: List<Measurement>, meds: Int, reminders: List<Reminder>, onOpenDiary: () -> Unit, onOpenReminders: () -> Unit, onSavePressurePulse: (Measurement, Measurement) -> Unit) {
    var showPressurePulse by remember { mutableStateOf(false) }""",
    "home screen signature"
)
once(
    '        item { Text("Последние показатели",fontSize=17.sp,fontWeight=FontWeight.Bold) }',
    """        item {
            Button(onClick = { showPressurePulse = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Записать давление и пульс")
            }
        }
        item { Text("Последние показатели",fontSize=17.sp,fontWeight=FontWeight.Bold) }""",
    "home quick-add button"
)
once(
    """    }
}

@Composable private fun MiniStat""",
    """    }
    if (showPressurePulse) PressurePulseDialog(onDismiss = { showPressurePulse = false }, onSave = { pressure, pulse -> onSavePressurePulse(pressure, pulse); showPressurePulse = false })
}

@Composable private fun MiniStat""",
    "home quick-add dialog"
)
once(
    "@Composable private fun MeasurementsScreen(items: List<Measurement>, onAdd: (Measurement) -> Unit, onDelete: (Measurement) -> Unit) {",
    """@Composable private fun MeasurementsScreen(items: List<Measurement>, onAdd: (Measurement) -> Unit, onSavePressurePulse: (Measurement, Measurement) -> Unit, onDelete: (Measurement) -> Unit) {""",
    "diary screen signature"
)
once(
    """    var show by remember { mutableStateOf(false) }
    ScreenTitle("Дневник показателей", "Давление, пульс, вес, талия, сон, шаги, вода, тренировки и самочувствие")
    Button(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Добавить измерение") }""",
    """    var show by remember { mutableStateOf(false) }
    var showPressurePulse by remember { mutableStateOf(false) }
    ScreenTitle("Дневник здоровья", "Давление, пульс и остальные показатели")
    Button(onClick = { showPressurePulse = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Записать давление и пульс") }
    OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Edit, null); Spacer(Modifier.width(8.dp)); Text("Добавить другой показатель") }""",
    "diary quick-add controls"
)
once(
    """    if (show) MeasurementDialog(onDismiss = { show = false }, onSave = { onAdd(it); show = false })
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MeasurementDialog""",
    """    if (show) MeasurementDialog(onDismiss = { show = false }, onSave = { onAdd(it); show = false })
    if (showPressurePulse) PressurePulseDialog(onDismiss = { showPressurePulse = false }, onSave = { pressure, pulse -> onSavePressurePulse(pressure, pulse); showPressurePulse = false })
}

@Composable private fun PressurePulseDialog(onDismiss: () -> Unit, onSave: (Measurement, Measurement) -> Unit) {
    var systolic by remember { mutableStateOf("") }
    var diastolic by remember { mutableStateOf("") }
    var pulseValue by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val upper = systolic.replace(',', '.').toDoubleOrNull()
    val lower = diastolic.replace(',', '.').toDoubleOrNull()
    val pulse = pulseValue.replace(',', '.').toDoubleOrNull()
    val valid = upper != null && lower != null && pulse != null && upper > lower && upper > 0 && lower > 0 && pulse > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Давление и пульс") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Введите значения с одного измерения", color = Muted, fontSize = 12.sp)
                OutlinedTextField(systolic, { systolic = it }, label = { Text("Верхнее давление") }, suffix = { Text("мм рт. ст.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(diastolic, { diastolic = it }, label = { Text("Нижнее давление") }, suffix = { Text("мм рт. ст.") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pulseValue, { pulseValue = it }, label = { Text("Пульс") }, suffix = { Text("уд/мин") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Заметка (необязательно)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (upper != null && lower != null && upper <= lower) Text("Верхнее давление должно быть выше нижнего.", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                Text("Обе записи сохраняются вместе с одинаковыми датой и временем.", color = Muted, fontSize = 11.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val timestamp = System.currentTimeMillis()
                onSave(
                    Measurement(type = "Давление", value1 = upper!!, value2 = lower!!, unit = "мм рт. ст.", note = note.trim(), measuredAt = timestamp),
                    Measurement(type = "Пульс", value1 = pulse!!, unit = "уд/мин", note = note.trim(), measuredAt = timestamp)
                )
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MeasurementDialog""",
    "combined pressure and pulse dialog"
)

main_path.write_text(main, encoding="utf-8")

manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = manifest.replace('android:label="Моё здоровье 360"', 'android:label="Моё здоровье"')
manifest_path.write_text(manifest, encoding="utf-8")

ai_path = app / "src/main/java/ru/health360/app/ai/LocalHealthAssistant.kt"
if ai_path.exists():
    ai = ai_path.read_text(encoding="utf-8")
    ai = ai.replace("«Здоровье 360»", "«Моё здоровье»").replace("ЗДОРОВЬЕ 360 · ИИ", "МОЁ ЗДОРОВЬЕ · ИИ")
    ai_path.write_text(ai, encoding="utf-8")

permissions_path = app / "src/main/java/ru/health360/app/PermissionsRationaleActivity.kt"
if permissions_path.exists():
    ptxt = permissions_path.read_text(encoding="utf-8").replace("Моё здоровье 360", "Моё здоровье")
    permissions_path.write_text(ptxt, encoding="utf-8")

# Bump version after the existing build-info patch has set its previous version.
gradle_path = app / "build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = gradle.replace("versionCode = 7", "versionCode = 8").replace('versionName = "1.4.1"', 'versionName = "1.5.0"')
if "versionCode = 8" not in gradle or 'versionName = "1.5.0"' not in gradle:
    raise SystemExit("Could not set version 1.5.0 / build 8")
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
if readme_path.exists():
    readme = readme_path.read_text(encoding="utf-8")
    addition = """## Обновление 1.5.0
- Название приложения в интерфейсе и на Android: «Моё здоровье».
- Добавлена быстрая совместная запись верхнего/нижнего давления и пульса с общей датой и временем. Кнопка доступна на главном экране и в дневнике.
- Проверяется корректность ввода: все три значения должны быть числами, верхнее давление должно быть выше нижнего.
- Внутренний идентификатор приложения и база данных сохранены, чтобы не терять совместимость с установленной версией.
"""
    if "## Обновление 1.5.0" not in readme:
        readme = readme.replace("## Ограничения", addition + "\n## Ограничения")
    readme_path.write_text(readme, encoding="utf-8")

# Guard against silently shipping a partial patch.
for required in ("Записать давление и пульс", "fun PressurePulseDialog", "МОЁ ЗДОРОВЬЕ"):
    if required not in main:
        raise SystemExit("Validation failed: " + required)
print("Health360 1.5.0: combined BP+pulse logging, Russian app name, version 8 integrated.")
