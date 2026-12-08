from pathlib import Path
import re
root = Path(__file__).resolve().parents[2] / "Health360"
src = root / "app/src/main/java"
# Replace the three cramped analytics actions with independent full-width rows.
main = next(src.rglob("MainActivity.kt"))
s = main.read_text()
for callback in ("onExport", "onImport", "onPdf"):
    pattern = r'(OutlinedButton\(onClick = '+callback+r', modifier = )Modifier\.weight\(1f\)'
    s, n = re.subn(pattern, r'\1Modifier.fillMaxWidth()', s)
    if not n:
        raise SystemExit("Missing analytics action: "+callback)
# Locate the common parent Row and turn it into a Column.
pos = s.index("OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth()")
start = s.rfind("Row(", 0, pos)
if start < 0: raise SystemExit("Analytics row missing")
end = s.index("{", start)
header = s[start:end]
s = s[:start] + "Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) " + s[end:]
main.write_text(s)
# Stack assistant quick actions rather than splitting Russian words.
ai = next(src.rglob("*Assistant*.kt"))
s = ai.read_text()
pos = s.index('"Динамика"')
start = s.rfind("Row(", 0, pos)
if start < 0: raise SystemExit("Assistant actions row missing")
end = s.index("{", start)
# Only modify the immediate action row, not surrounding screen structure.
if pos-end > 2500: raise SystemExit("Unexpected assistant layout")
depth = 1
i = end+1
while depth and i < len(s):
    if s[i] == "{": depth += 1
    elif s[i] == "}": depth -= 1
    i += 1
block = s[end:i]
block = re.sub(r'Modifier\.weight\(1f\)', 'Modifier.fillMaxWidth()', block)
s = s[:start] + "Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) " + block + s[i:]
ai.write_text(s)
g = root / "app/build.gradle.kts"
s = g.read_text().replace('versionCode = 15','versionCode = 16').replace('versionName = "1.7.4"','versionName = "1.7.5"')
assert 'versionCode = 16' in s and 'versionName = "1.7.5"' in s
g.write_text(s)
(root / "CHANGELOG-1.7.5.txt").write_text("Улучшено отображение кнопок аналитики и быстрых действий помощника. Исправлены переносы текста на узких экранах.\n", encoding="utf-8")
