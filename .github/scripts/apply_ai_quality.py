from pathlib import Path
root = Path(__file__).resolve().parents[2] / "Health360"
p = root / "app/src/main/java/ru/health360/app/ai/LocalHealthAssistant.kt"
s = p.read_text(encoding="utf-8")
old = 'if (allQ || bpQ || trendQ || (!pulseQ && !sleepQ && !weightQ && !medsQ)) {'
new = 'if (allQ || bpQ || trendQ) {'
if new not in s:
    if old not in s: raise SystemExit("AI intent routing patch point not found")
    s = s.replace(old, new, 1)

old_all = 'val allQ = listOf("отчёт", "сводк", "общее", "здоровь", "состояни", "анализируй", "проанализируй").any(q::contains)'
new_all = 'val allQ = listOf("отчёт", "сводк", "общее", "здоровь", "состояни", "все данные", "всё", "полный анализ", "общий анализ").any(q::contains)'
if new_all not in s:
    if old_all not in s: raise SystemExit("AI global-intent routing patch point not found")
    s = s.replace(old_all, new_all, 1)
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
                    val allRows = all.filter { it.type.equals(type, true) }.sortedBy { it.measuredAt }
                    val periodDays = when {
                        q.contains("сегодня") -> 1
                        q.contains("недел") || q.contains("7 дней") -> 7
                        q.contains("квартал") || q.contains("90 дней") -> 90
                        q.contains("год") || q.contains("365 дней") -> 365
                        else -> 30
                    }
                    val rows = allRows.filter { it.measuredAt >= now - periodDays * 86400000L }
                    out += "$type: ${rows.size} записей за выбранный период (всего: ${allRows.size})."
                    if (rows.isEmpty()) {
                        out += "За последние ${periodDays} дн. записей нет."
                    } else {
                        val first = rows.first()
                        val last = rows.last()
                        if (type.equals("Давление", true) && rows.all { it.value2 != null }) {
                            out += "Среднее за период: ${rows.map { it.value1 }.average().toInt()}/${rows.mapNotNull { it.value2 }.average().toInt()} мм рт. ст."
                            out += "Диапазон верхнего давления: ${rows.minOf { it.value1 }.toInt()}–${rows.maxOf { it.value1 }.toInt()} мм рт. ст."
                        } else {
                            out += "Среднее: ${"%.2f".format(Locale.US, rows.map { it.value1 }.average())} ${last.unit}; минимум: ${rows.minOf { it.value1 }}; максимум: ${rows.maxOf { it.value1 }}."
                        }
                        if (rows.size >= 2) {
                            val delta = last.value1 - first.value1
                            out += "Изменение от первой до последней записи: ${"%+.2f".format(Locale.US, delta)} ${last.unit}."
                        }
                        out += "Последние записи:"
                        rows.takeLast(5).asReversed().forEach { row ->
                            val second = row.value2?.let { " / $it" }.orEmpty()
                            out += "${date(row.measuredAt)} — ${row.value1}$second ${row.unit}. ${row.note}".trim()
                        }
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
