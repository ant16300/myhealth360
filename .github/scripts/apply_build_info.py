from pathlib import Path

root = Path(__file__).resolve().parents[2] / "Health360"
main_path = root / "app/src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

context_line = "    val context = androidx.compose.ui.platform.LocalContext.current\n"
context_patch = (
    context_line
    + "    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }\n"
    + "    val buildNumber = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) packageInfo.longVersionCode else packageInfo.versionCode.toLong()\n"
)
if "val buildNumber =" not in main:
    if context_line not in main:
        raise SystemExit("Cannot find Compose context insertion point")
    main = main.replace(context_line, context_patch, 1)

old_header = 'Column(Modifier.weight(1f).padding(start = 11.dp)) { Text("МОЁ ЗДОРОВЬЕ 360", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("Личный журнал здоровья", color = Muted, fontSize = 11.sp) }'
new_header = 'Column(Modifier.weight(1f).padding(start = 11.dp)) { Text("МОЁ ЗДОРОВЬЕ 360", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("Личный журнал здоровья", color = Muted, fontSize = 11.sp); Text("Версия ${packageInfo.versionName ?: \"—\"} · сборка $buildNumber", color = Muted, fontSize = 9.sp) }'
if "сборка $buildNumber" not in main:
    if old_header not in main:
        raise SystemExit("Cannot find app header insertion point")
    main = main.replace(old_header, new_header, 1)
main_path.write_text(main, encoding="utf-8")

gradle_path = root / "app/build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = gradle.replace("versionCode = 4", "versionCode = 7")
gradle = gradle.replace('versionName = "1.3.0"', 'versionName = "1.4.1"')
if "versionCode = 7" not in gradle:
    raise SystemExit("Could not increment Android build number")
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
readme = readme_path.read_text(encoding="utf-8")
entry = "- В шапке приложения отображаются версия и фактический номер сборки Android-пакета (versionCode).\n"
if entry not in readme:
    readme = readme.replace("## Обновление 1.3.0", "## Обновление 1.3.0\n" + entry, 1)
readme_path.write_text(readme, encoding="utf-8")

print("Build number UI and versionCode 7 applied")
