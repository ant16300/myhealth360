from pathlib import Path
import re

root = Path(__file__).resolve().parents[2] / "Health360"
app = root / "app"
main_path = app / "src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

# RuStore is the update channel. Never sideload APKs or request package-install privilege.
main = main.replace("import ru.health360.app.update.AppUpdateManager\n", "")
main = main.replace("import ru.health360.app.update.AppRelease\n", "")
main = main.replace("        AppUpdateManager.schedule(this)\n", "")
main = re.sub(
    r"\n    LaunchedEffect\(Unit\) \{\n        runCatching \{\n            withContext\(Dispatchers.IO\) \{ AppUpdateManager.check\(context\) \}\n                \?\.let \{ AppUpdateManager.notifyUpdate\(context, it\) \}\n        \}\n    \}",
    "",
    main,
    count=1,
)

about_start = main.find("@Composable private fun AboutAppScreen")
if about_start < 0:
    raise SystemExit("AboutAppScreen was not found")
update_marker = main.find('Text("Обновления"', about_start)
if update_marker >= 0:
    block_start = main.rfind("        item {", about_start, update_marker)
    next_item = main.find('        item {\n            AboutInfoCard("Назначение приложения"', update_marker)
    if block_start < 0 or next_item < 0:
        raise SystemExit("Could not isolate updater panel in AboutAppScreen")
    main = main[:block_start] + main[next_item:]

main = re.sub(
    r"    val scope = rememberCoroutineScope\(\)\n"
    r"    var updateRelease by remember \{ mutableStateOf<AppRelease\?>\(null\) \}\n"
    r"    var updateStatus by remember \{ mutableStateOf\(.*?\) \}\n"
    r"    var checkingUpdate by remember \{ mutableStateOf\(true\) \}\n"
    r"    LaunchedEffect\(Unit\) \{.*?\n    \}\n(?=    LazyColumn\()",
    "",
    main,
    count=1,
    flags=re.S,
)

donation = r"""        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Добровольная поддержка автора", color = Mint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        "Если приложение оказалось полезным и вы сами хотите поддержать его дальнейшую разработку, вы можете по собственному желанию перевести любую сумму автору. Это исключительно добровольный безвозмездный перевод от пользователя автору, а не оплата приложения, товаров, работ, услуг, подписки или доступа к функциям.",
                        color = Color.White, fontSize = 12.sp, lineHeight = 17.sp
                    )
                    Text(
                        "Перевод не обязателен и не влияет на доступность, набор функций, работу или обновления приложения. Никаких встречных услуг, преимуществ или особого статуса за перевод не предоставляется. Отказ от перевода никак не ограничивает использование приложения.",
                        color = Muted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                    Text("Кошелёк YooMoney", color = Muted, fontSize = 11.sp)
                    Text("4100119455641770", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    var copied by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString("4100119455641770"))
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (copied) "Номер кошелька скопирован" else "Скопировать номер кошелька")
                    }
                    Text(
                        "Перевод совершается пользователем самостоятельно в выбранном им платёжном сервисе. Приложение не принимает и не обрабатывает платежи.",
                        color = Muted, fontSize = 10.sp, lineHeight = 14.sp
                    )
                }
            }
        }
"""
anchor = '        item {\n            Text("Используя приложение, вы подтверждаете'
if anchor not in main:
    raise SystemExit("About screen legal-links anchor not found")
if "Добровольная поддержка автора" not in main:
    main = main.replace(anchor, donation + anchor, 1)

compatibility = '''        item {
            AboutInfoCard("Совместимость",
                "Приложение не требует Google Play Services, Google-аккаунта, Firebase или Google Play Integrity. Дневник, лекарства, напоминания, архив и локальный помощник работают на устройстве. Health Connect — необязательная интеграция: если поставщик Health Connect отсутствует, импорт шагов и сна просто недоступен.")
        }
'''
compat_anchor = '        item {\n            AboutInfoCard("Данные и конфиденциальность",'
if "AboutInfoCard(\"Совместимость\"" not in main:
    if compat_anchor not in main:
        raise SystemExit("About screen privacy section anchor not found")
    main = main.replace(compat_anchor, compatibility + compat_anchor, 1)

gradle_path = app / "build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
version_lines = gradle.splitlines()
code_index = next((i for i, line in enumerate(version_lines) if line.strip().startswith("versionCode")), None)
name_index = next((i for i, line in enumerate(version_lines) if line.strip().startswith("versionName")), None)
if code_index is None or name_index is None:
    raise SystemExit("Could not safely locate Android version metadata")
code_line = version_lines[code_index]
code_prefix = code_line[:len(code_line) - len(code_line.lstrip())]
version_lines[code_index] = code_prefix + "versionCode = 11"
name_line = version_lines[name_index]
name_prefix = name_line[:len(name_line) - len(name_line.lstrip())]
version_lines[name_index] = name_prefix + 'versionName = "1.7.0"'
gradle = "\n".join(version_lines) + "\n"
gradle_path.write_text(gradle, encoding="utf-8")
manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = re.sub(r"\s*<uses-permission android:name=\"android.permission.REQUEST_INSTALL_PACKAGES\"\s*/>", "", manifest)
manifest = re.sub(
    r"\s*<provider\s+android:name=\"androidx.core.content.FileProvider\".*?</provider>",
    "",
    manifest,
    flags=re.S,
)
manifest_path.write_text(manifest, encoding="utf-8")
file_paths = app / "src/main/res/xml/file_paths.xml"
if file_paths.exists():
    file_paths.unlink()

health_path = app / "src/main/java/ru/health360/app/health/HealthConnectSync.kt"
if health_path.exists():
    health = health_path.read_text(encoding="utf-8")
    if "Health Connect недоступен" not in health:
        raise SystemExit("Health Connect unavailable-provider fallback is missing")

# Audit runtime dependencies, not Maven repository names or build-time KSP tooling.
for forbidden in (
    "com.google.android.gms:play-services",
    "com.google.firebase:",
    "com.google.android.play:integrity",
    "com.google.android.play:core",
):
    if forbidden in gradle:
        raise SystemExit(f"Forbidden Google Play runtime dependency found: {forbidden}")

main_path.write_text(main, encoding="utf-8")
if "AppUpdateManager" in main or "AppRelease" in main:
    raise SystemExit("GitHub sideload updater reference remains in MainActivity")
if "Добровольная поддержка автора" not in main:
    raise SystemExit("Donation section was not added")
if "REQUEST_INSTALL_PACKAGES" in manifest:
    raise SystemExit("REQUEST_INSTALL_PACKAGES is still present")
if "versionCode = 11" not in gradle or 'versionName = "1.7.0"' not in gradle:
    raise SystemExit("Version metadata was not updated")
print("RuStore compatibility: no GMS runtime SDK, optional Health Connect, RuStore-managed updates, no sideload permission, voluntary support section added")
, gradle)
if not code_match or not name_match:
    raise SystemExit("Could not safely locate Android version metadata")
gradle = re.sub(r"(?m)^(\\s*versionCode\\s*=\\s*)\\d+\\s*$", r"\\g<1>11", gradle, count=1)
gradle = re.sub(r'(?m)^(\\s*versionName\\s*=\\s*)"[^"]+"\\s*gradle_path.write_text(gradle, encoding="utf-8")

manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = re.sub(r"\s*<uses-permission android:name=\"android.permission.REQUEST_INSTALL_PACKAGES\"\s*/>", "", manifest)
manifest = re.sub(
    r"\s*<provider\s+android:name=\"androidx.core.content.FileProvider\".*?</provider>",
    "",
    manifest,
    flags=re.S,
)
manifest_path.write_text(manifest, encoding="utf-8")
file_paths = app / "src/main/res/xml/file_paths.xml"
if file_paths.exists():
    file_paths.unlink()

health_path = app / "src/main/java/ru/health360/app/health/HealthConnectSync.kt"
if health_path.exists():
    health = health_path.read_text(encoding="utf-8")
    if "Health Connect недоступен" not in health:
        raise SystemExit("Health Connect unavailable-provider fallback is missing")

# Audit runtime dependencies, not Maven repository names or build-time KSP tooling.
for forbidden in (
    "com.google.android.gms:play-services",
    "com.google.firebase:",
    "com.google.android.play:integrity",
    "com.google.android.play:core",
):
    if forbidden in gradle:
        raise SystemExit(f"Forbidden Google Play runtime dependency found: {forbidden}")

main_path.write_text(main, encoding="utf-8")
if "AppUpdateManager" in main or "AppRelease" in main:
    raise SystemExit("GitHub sideload updater reference remains in MainActivity")
if "Добровольная поддержка автора" not in main:
    raise SystemExit("Donation section was not added")
if "REQUEST_INSTALL_PACKAGES" in manifest:
    raise SystemExit("REQUEST_INSTALL_PACKAGES is still present")
if "versionCode = 11" not in gradle or 'versionName = "1.7.0"' not in gradle:
    raise SystemExit("Version metadata was not updated")
print("RuStore compatibility: no GMS runtime SDK, optional Health Connect, RuStore-managed updates, no sideload permission, voluntary support section added")
, r'\\g<1>"1.7.0"', gradle, count=1)
gradle_path.write_text(gradle, encoding="utf-8")

manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
manifest = re.sub(r"\s*<uses-permission android:name=\"android.permission.REQUEST_INSTALL_PACKAGES\"\s*/>", "", manifest)
manifest = re.sub(
    r"\s*<provider\s+android:name=\"androidx.core.content.FileProvider\".*?</provider>",
    "",
    manifest,
    flags=re.S,
)
manifest_path.write_text(manifest, encoding="utf-8")
file_paths = app / "src/main/res/xml/file_paths.xml"
if file_paths.exists():
    file_paths.unlink()

health_path = app / "src/main/java/ru/health360/app/health/HealthConnectSync.kt"
if health_path.exists():
    health = health_path.read_text(encoding="utf-8")
    if "Health Connect недоступен" not in health:
        raise SystemExit("Health Connect unavailable-provider fallback is missing")

# Audit runtime dependencies, not Maven repository names or build-time KSP tooling.
for forbidden in (
    "com.google.android.gms:play-services",
    "com.google.firebase:",
    "com.google.android.play:integrity",
    "com.google.android.play:core",
):
    if forbidden in gradle:
        raise SystemExit(f"Forbidden Google Play runtime dependency found: {forbidden}")

main_path.write_text(main, encoding="utf-8")
if "AppUpdateManager" in main or "AppRelease" in main:
    raise SystemExit("GitHub sideload updater reference remains in MainActivity")
if "Добровольная поддержка автора" not in main:
    raise SystemExit("Donation section was not added")
if "REQUEST_INSTALL_PACKAGES" in manifest:
    raise SystemExit("REQUEST_INSTALL_PACKAGES is still present")
if "versionCode = 11" not in gradle or 'versionName = "1.7.0"' not in gradle:
    raise SystemExit("Version metadata was not updated")
print("RuStore compatibility: no GMS runtime SDK, optional Health Connect, RuStore-managed updates, no sideload permission, voluntary support section added")
