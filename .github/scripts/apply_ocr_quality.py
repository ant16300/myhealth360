from pathlib import Path
import re

root = Path(__file__).resolve().parents[2] / "Health360"
app = root / "app"
photo_path = app / "src/main/java/ru/health360/app/ai/LabPhotoScreen.kt"
source = photo_path.read_text(encoding="utf-8")

# Preprocess photographs for OCR: cap huge images, enlarge small ones, and
# convert to grayscale. Keep the original file untouched in the medical archive.
source = source.replace(
    "import android.graphics.BitmapFactory\n",
    "import android.graphics.BitmapFactory\nimport android.graphics.Bitmap\nimport android.graphics.Canvas\nimport android.graphics.ColorMatrix\nimport android.graphics.ColorMatrixColorFilter\nimport android.graphics.Paint\n"
)
source = source.replace(
    "            var bitmap: android.graphics.Bitmap? = null\n",
    "            var bitmap: android.graphics.Bitmap? = null\n            var ocrBitmap: android.graphics.Bitmap? = null\n",
    1
)
old_image = """                bitmap = decodedBitmap
                val tess = TessBaseAPI()"""
new_image = """                bitmap = decodedBitmap
                val preparedBitmap = prepareForOcr(decodedBitmap)
                ocrBitmap = preparedBitmap
                val tess = TessBaseAPI()"""
if old_image not in source:
    raise SystemExit("OCR image preparation insertion point not found")
source = source.replace(old_image, new_image, 1)

old_ocr = """                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                tess.setImage(decodedBitmap)
                val result = tess.getUTF8Text()?.trim().orEmpty()"""
new_ocr = """                tess.setVariable("preserve_interword_spaces", "1")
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
                }.orEmpty()"""
if old_ocr not in source:
    raise SystemExit("OCR segmentation block not found")
source = source.replace(old_ocr, new_ocr, 1)

source = source.replace(
    "                runCatching { bitmap?.recycle() }\n",
    "                runCatching { ocrBitmap?.recycle() }\n                runCatching { bitmap?.recycle() }\n",
    1
)

# A lab row may omit a printed reference range. Preserve the value and unit
# for manual verification instead of silently discarding the whole row.
old_parser = r'''    val regex = Regex("""^(.{2,65}?)\s+($number)\s*([A-Za-zА-Яа-яµμ%/³^0-9._-]{0,16})\s+""" + range + """\s*$""", RegexOption.IGNORE_CASE)'''
new_parser = r'''    val regex = Regex("""^(.{2,65}?)\s+($number)\s*([A-Za-zА-Яа-яµμ%/³^0-9._-]{0,16}?)\s*(?:($number)\s*[-–—]\s*($number))?\s*$""", RegexOption.IGNORE_CASE)'''
if old_parser not in source:
    raise SystemExit("Lab marker parser regex not found")
source = source.replace(old_parser, new_parser, 1)

old_ref = '''        val ref = match.groupValues[4].replace(" ", "") + "–" + match.groupValues[5].replace(" ", "")'''
new_ref = '''        val ref = if (match.groupValues[4].isNotBlank() && match.groupValues[5].isNotBlank()) {
            match.groupValues[4].replace(" ", "") + "–" + match.groupValues[5].replace(" ", "")
        } else ""'''
if old_ref not in source:
    raise SystemExit("Lab marker reference extraction not found")
source = source.replace(old_ref, new_ref, 1)

# Insert a reusable, conservative bitmap preparation helper.
helper = r'''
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

'''
if "private fun prepareForOcr(source: Bitmap)" not in source:
    marker = "\nprivate data class LabMarker"
    if marker not in source:
        raise SystemExit("LabMarker insertion point not found")
    source = source.replace(marker, "\n" + helper + marker, 1)

photo_path.write_text(source, encoding="utf-8")


# Show the actual Android build number in the header and About screen.
main_path = app / "src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")
if "import androidx.core.content.pm.PackageInfoCompat" not in main:
    main = main.replace(
        "import androidx.activity.ComponentActivity\n",
        "import androidx.activity.ComponentActivity\nimport androidx.core.content.pm.PackageInfoCompat\n",
        1
    )
old_header = 'Text("Версия ${packageInfo.versionName ?: "—"}", color = Muted, fontSize = 9.sp)'
new_header = 'Text("Версия ${packageInfo.versionName ?: "—"} · сборка ${PackageInfoCompat.getLongVersionCode(packageInfo)}", color = Muted, fontSize = 9.sp)'
if new_header not in main:
    if old_header not in main: raise SystemExit("Version header patch point not found")
    main = main.replace(old_header, new_header, 1)
old_about = 'else -> AboutAppScreen(version = packageInfo.versionName ?: "—")'
new_about = 'else -> AboutAppScreen(version = "${packageInfo.versionName ?: "—"} · сборка ${PackageInfoCompat.getLongVersionCode(packageInfo)}")'
if new_about not in main:
    if old_about not in main: raise SystemExit("About screen version patch point not found")
    main = main.replace(old_about, new_about, 1)
main_path.write_text(main, encoding="utf-8")

# Bump version only after the common RuStore compatibility patch has set 1.7.0.
gradle_path = app / "build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = re.sub(r"versionCode\s*=\s*\d+", "versionCode = 15", gradle, count=1)
gradle = re.sub(r'versionName\s*=\s*"[^"]+"', 'versionName = "1.7.4"', gradle, count=1)
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
readme = readme_path.read_text(encoding="utf-8")
readme = readme.replace("# Моё здоровье 360", "# Моё здоровье", 1)
readme += """

## Обновление 1.7.4
- Улучшена обработка фото перед OCR: ограничение размера, увеличение небольших изображений и перевод в оттенки серого.
- Текст распознаётся в нескольких режимах сегментации страницы; выбирается наиболее информативный результат.
- Строки анализов без распознанного референсного диапазона больше не отбрасываются целиком — значение и единица остаются доступны для ручной проверки.
- В шапке и разделе «О приложении» показывается не только версия, но и фактический номер сборки Android-пакета.
- Исправлена маршрутизация вопросов по отдельным показателям: запросы вроде «проанализируй сатурацию» больше не запускают несвязанный общий отчёт.
- Улучшено распознавание единиц измерения с цифрами (например, 10⁹/л).\n- Исходное изображение не изменяется; автоматические результаты по-прежнему требуют сверки с оригинальным бланком.
"""
readme_path.write_text(readme, encoding="utf-8")

print("OCR quality pass applied; version 1.7.4 (versionCode 15)")
