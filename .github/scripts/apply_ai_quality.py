from pathlib import Path
root = Path(__file__).resolve().parents[2] / "Health360"
p = root / "app/src/main/java/ru/health360/app/ai/LocalHealthAssistant.kt"
s = p.read_text(encoding="utf-8")
old = 'if (allQ || bpQ || trendQ || (!pulseQ && !sleepQ && !weightQ && !medsQ)) {'
new = 'if (allQ || bpQ || trendQ) {'
if new not in s:
    if old not in s: raise SystemExit("AI intent routing patch point not found")
    s = s.replace(old, new, 1)
old = '''        if (out.isEmpty()) out += "Могу разобрать давление, пульс, сон, вес, препараты и динамику. Например: «Какое среднее давление за месяц?» или «Сделай общий отчёт»."'''
new = '''        if (out.isEmpty()) {
            val queryWords = q.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length >= 4 }
            val availableTypes = all.map { it.type }.distinct()
            val matchedTypes = availableTypes.filter { type ->
                val normalizedType = type.lowercase(Locale.ROOT)
                q.contains(normalizedType) || normalizedType.split(Regex("""[^\p{L}\p{N}]+""")).any { token -> token.length >= 4 && queryWords.any { it.contains(token) || token.contains(it) } }
            }
            if (matchedTypes.isNotEmpty()) {
                out += "ПОКАЗАТЕЛИ ИЗ ДНЕВНИКА"
                matchedTypes.forEach { type ->
                    val rows = all.filter { it.type.equals(type, true) }.sortedByDescending { it.measuredAt }
                    out += "$type: ${rows.size} записей. Последние значения:"
                    rows.take(5).forEach { row ->
                        val second = row.value2?.let { " / ${it}" }.orEmpty()
                        out += "${date(row.measuredAt)} — ${row.value1}$second ${row.unit}. ${row.note}".trim()
                    }
                }
                out += "Я нашёл совпадающие записи в дневнике. Если ты имел в виду другой показатель, уточни его название."
            } else if (listOf("показател", "дневник", "что запис", "мои данные", "какие данные").any(q::contains)) {
                out += "В ДНЕВНИКЕ ЕСТЬ"
                if (availableTypes.isEmpty()) out += "Пока нет сохранённых измерений."
                else availableTypes.forEach { type -> out += "$type — ${all.count { it.type.equals(type, true) }} записей." }
            } else {
                out += "Я пока не распознал тему вопроса и не хочу придумывать ответ. Сейчас могу анализировать сохранённые показатели: ${availableTypes.distinct().joinToString(", ").ifBlank { "пока нет записей" }}, давление, пульс, сон, вес, препараты и их отметки. Уточни, какой показатель или запись нужно разобрать."
            }
        }'''
if new not in s:
    if old not in s: raise SystemExit("AI fallback patch point not found")
    s = s.replace(old, new, 1)
s = s.replace('Локальный анализ · без передачи данных', 'Локальный анализ записей · без передачи данных')
s = s.replace('Ответы формируются на устройстве по сохранённым данным и медицинским правилам.', 'Анализ выполняется на устройстве по сохранённым записям и правилам; это не генеративная языковая модель.')
p.write_text(s, encoding="utf-8")
print("AI routing improved: unknown questions no longer trigger an unrelated blood-pressure report; matching arbitrary diary metrics are surfaced; limitations are stated honestly")
