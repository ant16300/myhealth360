from pathlib import Path

root = Path(__file__).resolve().parents[2] / "Health360"
required = [
    root / "app/src/main/java/ru/health360/app/MainActivity.kt",
    root / "app/src/main/java/ru/health360/app/data/HealthDatabase.kt",
    root / "app/src/main/java/ru/health360/app/health/HealthConnectSync.kt",
    root / "app/src/main/java/ru/health360/app/PermissionsRationaleActivity.kt",
    root / "app/src/main/AndroidManifest.xml",
]
missing = [str(path) for path in required if not path.is_file()]
if missing:
    raise SystemExit("Missing required Health360 files: " + ", ".join(missing))

main_path = required[0]
main = main_path.read_text(encoding="utf-8")

def replace_once(old, new, label):
    global main
    if new in main:
        return
    if old not in main:
        raise SystemExit(f"Cannot apply Health360 1.3.0 change: {label}")
    main = main.replace(old, new, 1)

replace_once(
    "import androidx.compose.foundation.horizontalScroll\n",
    "import androidx.compose.foundation.horizontalScroll\nimport androidx.compose.foundation.verticalScroll\n",
    "verticalScroll import",
)
replace_once(
    "    val context = androidx.compose.ui.platform.LocalContext.current\n",
    "    val context = androidx.compose.ui.platform.LocalContext.current\n    var pendingImportBackup by remember { mutableStateOf<BackupPayload?>(null) }\n",
    "backup confirmation state",
)
replace_once(
    "    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(\"application/pdf\")) { uri ->\n",
    """    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val rows = dao.exportMeasurements().sortedBy { it.measuredAt }
                val csv = buildString {
                    append("Дата и время;Показатель;Значение 1;Значение 2;Единица;Заметка\\r\\n")
                    rows.forEach { row ->
                        val fields = listOf(dateTime(row.measuredAt), row.type, fmt(row.value1), row.value2?.let(::fmt).orEmpty(), row.unit, row.note)
                        append(fields.joinToString(";") { csvEscape(it) }).append("\\r\\n")
                    }
                }
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                    output.write(csv.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось записать CSV")
                Toast.makeText(context, "CSV-файл сохранён (${rows.size} записей)", Toast.LENGTH_LONG).show()
            }.onFailure { Toast.makeText(context, "Ошибка CSV: ${it.message}", Toast.LENGTH_LONG).show() }
        }
    }
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
""",
    "CSV export launcher",
)
replace_once(
    """                dao.replaceBackup(payload.measurements, payload.medicines, payload.reminders, payload.intakes)
                Toast.makeText(context, "Данные восстановлены. Документы архива нужно добавить повторно.", Toast.LENGTH_LONG).show()
""",
    "                pendingImportBackup = payload\n",
    "safe backup import",
)
replace_once(
    """                4 -> AnalyticsScreen(measurements, intakes, dao, onExport = { exportBackup.launch("health360-backup.json") }, onImport = { importBackup.launch(arrayOf("application/json", "text/*")) }, onPdf = { exportPdf.launch("health360-report.pdf") })
""",
    """                4 -> AnalyticsScreen(measurements, intakes, dao, onExport = { exportBackup.launch("health360-backup.json") }, onImport = { importBackup.launch(arrayOf("application/json", "text/*")) }, onPdf = { exportPdf.launch("health360-report.pdf") }, onCsv = { exportCsv.launch("health360-measurements.csv") })
""",
    "CSV screen callback",
)
replace_once(
    """    }
}


@Composable private fun ScreenTitle""",
    """    }
    pendingImportBackup?.let { payload ->
        AlertDialog(
            onDismissRequest = { pendingImportBackup = null },
            title = { Text("Восстановить резервную копию?") },
            text = { Text("Текущие измерения (${measurements.size}), препараты (${medicines.size}), напоминания (${reminders.size}) и журнал приёма будут заменены данными из файла: ${payload.measurements.size} измерений, ${payload.medicines.size} препаратов, ${payload.reminders.size} напоминаний. Документы архива в копию не входят.") },
            confirmButton = { TextButton(onClick = {
                pendingImportBackup = null
                scope.launch {
                    runCatching {
                        dao.replaceBackup(payload.measurements, payload.medicines, payload.reminders, payload.intakes)
                        Toast.makeText(context, "Данные восстановлены. Документы архива нужно добавить повторно.", Toast.LENGTH_LONG).show()
                    }.onFailure { Toast.makeText(context, "Ошибка восстановления: ${it.message}", Toast.LENGTH_LONG).show() }
                }
            }) { Text("Заменить данные") } },
            dismissButton = { TextButton(onClick = { pendingImportBackup = null }) { Text("Отмена") } }
        )
    }
}

private fun csvEscape(value: String): String = "\\\"${value.replace("\\\"", "\\\"\\\"")}\\\""


@Composable private fun ScreenTitle""",
    "backup confirmation dialog",
)
replace_once(
    "@Composable private fun AnalyticsScreen(items: List<Measurement>, intakes: List<MedicationIntake>, dao: HealthDao, onExport: () -> Unit, onImport: () -> Unit, onPdf: () -> Unit) {",
    "@Composable private fun AnalyticsScreen(items: List<Measurement>, intakes: List<MedicationIntake>, dao: HealthDao, onExport: () -> Unit, onImport: () -> Unit, onPdf: () -> Unit, onCsv: () -> Unit) {",
    "CSV analytics signature",
)
replace_once(
    """        OutlinedButton(onClick = onPdf, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(3.dp)); Text("PDF") }
    }
""",
    """        OutlinedButton(onClick = onPdf, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PictureAsPdf, null); Spacer(Modifier.width(3.dp)); Text("PDF") }
    }
    OutlinedButton(onClick = onCsv, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.TableChart, null); Spacer(Modifier.width(7.dp)); Text("Экспорт измерений в CSV (Excel)") }
""",
    "CSV analytics button",
)

main_path.write_text(main, encoding="utf-8")

gradle_path = root / "app/build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = gradle.replace('versionCode = 3', 'versionCode = 4').replace('versionName = "1.2.0"', 'versionName = "1.3.0"')
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
readme = readme_path.read_text(encoding="utf-8")
readme = readme.replace(
    "- Резервная копия JSON и восстановление измерений, препаратов, напоминаний и журнала приёма; PDF-отчёт с показателями и списком препаратов.",
    "- Резервная копия JSON и восстановление измерений, препаратов, напоминаний и журнала приёма с подтверждением перед заменой данных; PDF-отчёт с показателями и списком препаратов.\n- Экспорт измерений в CSV с UTF-8 BOM и разделителем «;» для Excel и табличных редакторов."
)
if "## Обновление 1.3.0" not in readme:
    readme = readme.replace(
        "## Ограничения",
        "## Обновление 1.3.0\n- Добавлен CSV-экспорт всех измерений с датой, типом, значениями, единицами и заметками.\n- Восстановление резервной копии требует подтверждения и показывает объём заменяемых данных.\n\n## Ограничения"
    )
readme_path.write_text(readme, encoding="utf-8")

for feature in ("ArchiveScreen", "AnalyticsScreen", "MedicinesScreen", "HealthConnectCard", "BackupPayload", "onCsv", "csvEscape"):
    if feature not in main:
        raise SystemExit(f"Required feature missing: {feature}")
if "versionName = \"1.3.0\"" not in gradle:
    raise SystemExit("Version update failed")
print("Health360 1.3.0 source validation passed")
