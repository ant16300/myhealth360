package ru.health360.app.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.health360.app.data.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val MintAI = Color(0xFF76E4CF)
private val PanelAI = Color(0xFF142327)
private val MutedAI = Color(0xFFA0B6B8)
private data class ChatMessage(val text: String, val user: Boolean)

@Composable
fun LocalHealthAssistantScreen(measurements: List<Measurement>, medicines: List<Medicine>, reminders: List<Reminder>, intakes: List<MedicationIntake>) {
    val engine = remember { LocalHealthAssistant() }
    val messages = remember { mutableStateListOf(ChatMessage("Привет! Я локальный ИИ-помощник «Моё здоровье». Анализирую сохранённые измерения, динамику показателей, препараты и отметки их приёма. Данные не отправляются в интернет.\n\nМогу составить сводку, разобрать давление и пульс, оценить динамику веса и сна, найти пробелы в дневнике и подготовить вопросы врачу. Я не ставлю диагнозы и не назначаю лечение.", false)) }
    var input by remember { mutableStateOf("") }
    fun ask(q: String) { if (q.isNotBlank()) { messages.add(ChatMessage(q.trim(), true)); messages.add(ChatMessage(engine.answer(q, measurements, medicines, reminders, intakes), false)); input = "" } }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            Surface(color = MintAI.copy(alpha = .14f), shape = RoundedCornerShape(14.dp)) { Icon(Icons.Default.AutoAwesome, null, tint = MintAI, modifier = Modifier.padding(11.dp).size(24.dp)) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) { Text("ИИ-помощник", fontSize = 21.sp, fontWeight = FontWeight.Bold); Text("Локальный анализ записей · без передачи данных", color = MutedAI, fontSize = 11.sp) }
            Surface(color = MintAI.copy(alpha = .12f), shape = RoundedCornerShape(30.dp)) { Text("НА УСТРОЙСТВЕ", color = MintAI, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(9.dp)) }
        }
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(onClick = { ask("Сделай полный отчёт о моём здоровье") }, label = { Text("Общий отчёт") })
            AssistChip(onClick = { ask("Проанализируй давление и пульс") }, label = { Text("Давление") })
            AssistChip(onClick = { ask("Что изменилось за последний месяц?") }, label = { Text("Динамика") })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(messages) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.user) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (m.user) Color(0xFF24534F) else PanelAI, shape = RoundedCornerShape(17.dp), modifier = Modifier.fillMaxWidth(if (m.user) .88f else .97f)) {
                        Column(Modifier.padding(13.dp)) { if (!m.user) Text("МОЁ ЗДОРОВЬЕ · ИИ", color = MintAI, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 5.dp)); Text(m.text, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp) }
                    }
                }
            }
        }
        OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 7.dp), placeholder = { Text("Спроси о своём здоровье…", fontSize = 12.sp) }, shape = RoundedCornerShape(18.dp), maxLines = 3, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), trailingIcon = { IconButton(onClick = { ask(input) }, enabled = input.isNotBlank()) { Icon(Icons.Default.Send, "Отправить", tint = MintAI) } })
        Text("Анализ выполняется на устройстве по сохранённым записям и правилам; это не генеративная языковая модель. Это информационный помощник, не врач.", color = MutedAI, fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.padding(bottom = 5.dp))
    }
}

private class LocalHealthAssistant {
    fun answer(question: String, all: List<Measurement>, meds: List<Medicine>, reminders: List<Reminder>, intakes: List<MedicationIntake>): String {
        val q = question.lowercase(Locale.ROOT); val now = System.currentTimeMillis()
        val pressure = all.filter { it.type.equals("Давление", true) && it.value2 != null }.sortedBy { it.measuredAt }
        val p30 = pressure.filter { it.measuredAt >= now - 30L * 86400000L }
        val pulse = all.filter { it.type.contains("пульс", true) }.sortedBy { it.measuredAt }
        val sleep = all.filter { it.type.equals("Сон", true) }.sortedBy { it.measuredAt }
        val weight = all.filter { it.type.equals("Вес", true) }.sortedBy { it.measuredAt }
        val recent = all.filter { it.measuredAt >= now - 30L * 86400000L }
        val allQ = listOf("отчёт", "сводк", "общее", "здоровь", "состояни", "все данные", "всё", "полный анализ", "общий анализ").any(q::contains)
        val bpQ = listOf("давлен", "гипертенз", "систол", "диастол").any(q::contains)
        val pulseQ = listOf("пульс", "чсс", "сердц").any(q::contains)
        val sleepQ = listOf("сон", "сплю", "спать").any(q::contains)
        val weightQ = listOf("вес", "похуд", "масса", "талия").any(q::contains)
        val medsQ = listOf("препарат", "лекарств", "таблет", "приём", "принима", "медикамент").any(q::contains)
        val trendQ = listOf("динамик", "изменил", "сравн", "месяц", "недел", "тенденц", "тренд").any(q::contains)
        val out = mutableListOf<String>()
        if (allQ || bpQ || trendQ) {
            out += "ДАВЛЕНИЕ"
            if (pressure.isEmpty()) out += "Нет сохранённых измерений давления. Добавь записи в дневник, и я смогу рассчитать среднее и тенденцию."
            else {
                val last = pressure.last(); out += "Последняя запись: ${last.value1.toInt()}/${last.value2!!.toInt()} мм рт. ст. (${date(last.measuredAt)}). Всего: ${pressure.size}; за 30 дней: ${p30.size}."
                if (p30.isNotEmpty()) {
                    out += "Среднее за 30 дней: ${p30.map { it.value1 }.average().toInt()}/${p30.mapNotNull { it.value2 }.average().toInt()} мм рт. ст."
                    val high = p30.count { it.value1 >= 140 || (it.value2 ?: 0.0) >= 90 }
                    out += "$high из ${p30.size} измерений за месяц достигали 140 систолического или 90 диастолического и выше. Это доля записей, не диагноз."
                    if (p30.size >= 4) { val half = p30.size / 2; val d = p30.drop(half).map { it.value1 }.average() - p30.take(half).map { it.value1 }.average(); out += "Верхнее давление во второй половине периода ${if (d > 2) "выросло" else if (d < -2) "снизилось" else "примерно не изменилось"} на ${abs(d).toInt()} мм рт. ст." }
                }
                if (last.value1 >= 180 || (last.value2 ?: 0.0) >= 120) out += "ВАЖНО: выраженное повышение. Повтори измерение после спокойного отдыха. При боли в груди, одышке, слабости/онемении, нарушении речи или зрения немедленно вызывай экстренную помощь."
                else if (last.value1 >= 140 || (last.value2 ?: 0.0) >= 90) out += "Последняя запись выше обычного ориентира. Важна серия корректных измерений в покое, а не одно число."
                else out += "Последняя запись ниже порога 140/90. Индивидуальная цель зависит от сопутствующих состояний."
            }
        }
        if (allQ || pulseQ) { out += "ПУЛЬС"; if (pulse.isEmpty()) out += "Отдельных записей пульса нет. Если пульс записан вторым значением давления, он пока не выделяется в отдельный показатель." else { val x = pulse.last(); out += "Последний: ${x.value1.toInt()} ${x.unit}; среднее по ${pulse.size} записям: ${pulse.map { it.value1 }.average().toInt()}." } }
        if (allQ || sleepQ) { out += "СОН"; if (sleep.isEmpty()) out += "Записей сна пока нет." else { val avg = sleep.takeLast(30).map { it.value1 }.average(); out += "Средняя длительность по последним ${sleep.size.coerceAtMost(30)} записям: ${"%.1f".format(Locale.US, avg)} ч. ${if (avg < 7) "Это меньше 7 часов; проверь, можно ли увеличить время сна." else "Длительность выглядит достаточной для большинства взрослых."}" } }
        if (allQ || weightQ) { out += "ВЕС"; if (weight.isEmpty()) out += "Записей веса пока нет." else { val a = weight.first(); val b = weight.last(); out += "Последнее значение: ${b.value1} ${b.unit}. Изменение от первой записи (${date(a.measuredAt)}): ${"%+.1f".format(Locale.US, b.value1-a.value1)} ${b.unit}." } }
        if (allQ || medsQ) { out += "ПРЕПАРАТЫ И ПРИЁМ"; val active = meds.filter { it.active }; out += "Активных препаратов: ${active.size}. Отметок приёма: ${intakes.size}. Включённых напоминаний: ${reminders.count { it.enabled }}."; active.forEach { out += "• ${it.name}: ${it.dose.ifBlank { "доза не указана" }}${if (it.schedule.isNotBlank()) "; схема: ${it.schedule}" else ""}." }; out += "Отметка в журнале не подтверждает фактический приём. Не меняй дозировки по моим ответам." }
        if (trendQ && !bpQ && !allQ) { out += "ЗА 30 ДНЕЙ"; out += "Всего записей: ${recent.size}; измерений давления: ${p30.size}; препаратов в списке: ${meds.size}." }
        if (out.isEmpty()) {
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
        }
        out += "Ограничения: выводы основаны только на внесённых данных; пропуски и ошибки ввода могут искажать картину. Не отменяй и не меняй лечение по моим ответам."
        return out.joinToString("\n\n")
    }
    private fun date(t: Long) = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(t))
}
