package ru.health360.app.ai

import ru.health360.app.data.Measurement
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class DiaryTopic { PRESSURE, PULSE, WEIGHT, SLEEP, WAIST, MEDICINES, ALL, UNKNOWN }
internal data class DiaryQuery(val topic: DiaryTopic, val days: Int)
internal class DiaryAnalytics(private val now: Long = System.currentTimeMillis()) {
    private val day = 86_400_000L
    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ё', 'е')
    fun parse(question: String, previous: DiaryQuery? = null): DiaryQuery {
        val q = normalize(question)
        val days = Regex("""(\d{1,4})\s*(?:дней|дня|день|суток)""").find(q)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1,3650)
            ?: when {
                "сегодня" in q || "сутки" in q -> 1
                "две недели" in q || "2 недели" in q -> 14
                "три недели" in q || "3 недели" in q -> 21
                "недел" in q -> 7
                "квартал" in q -> 90
                "месяц" in q -> 30
                "год" in q -> 365
                else -> previous?.days ?: 30
            }
        val topic = when {
            listOf("отчет","сводк","все показател","общий обзор").any(q::contains) -> DiaryTopic.ALL
            listOf("давлен","систол","диастол").any(q::contains) || Regex("""(?<![а-яa-z])ад(?![а-яa-z])""").containsMatchIn(q) -> DiaryTopic.PRESSURE
            listOf("пульс","чсс","сердцебиен","частот сокращен","частот сердечных сокращен").any(q::contains) -> DiaryTopic.PULSE
            listOf("вес","масс","взвеш","весил","весила","похудел","поправил").any(q::contains) -> DiaryTopic.WEIGHT
            listOf("тали","обхват живота","окружност живота","объем живота").any(q::contains) -> DiaryTopic.WAIST
            listOf("сон","сна","спал","сплю","спала","высыпал").any(q::contains) -> DiaryTopic.SLEEP
            listOf("лекарств","препарат","таблет","прием").any(q::contains) -> DiaryTopic.MEDICINES
            q.matches(Regex("""^(а\s+)?(за|покажи за|сравни за|и за)\s+.*""")) || q.matches(Regex("""^(а\s+)?(сегодня|за сегодня|за неделю|за месяц|раньше)\??$""")) -> previous?.topic ?: DiaryTopic.UNKNOWN
            else -> DiaryTopic.UNKNOWN
        }
        return DiaryQuery(topic, days)
    }
    fun guard(question: String): String? {
        val q = normalize(question)
        if (listOf("боль в груди","болит грудь","не могу дышать","не хватает воздуха","перекосило лицо","нарушение речи","не чувствую руку","потерял сознание","покончить с собой","убить себя").any(q::contains))
            return "Если это происходит сейчас, не ждите ответа приложения: обратитесь за экстренной помощью (112 в России). Дневник не может оценить срочность состояния."
        if (listOf("диагноз","чем леч","как леч","что выпить","что принимать","сколько принимать","какую доз","увеличить доз","уменьшить доз","отменить","назначь","назначить","совместим","можно ли пить","можно ли принимать","что со мной","что за болезнь","какое лекарство","какие лекарства пить","какие таблетки пить","как снизить давление","как повысить давление","как сбить давление","что делать при","опасно ли","это нормально").any(q::contains))
            return "Я не определяю диагноз, не назначаю и не отменяю лекарства, не подбираю дозировки и не оцениваю совместимость. Обсудите этот вопрос с врачом или фармацевтом. Могу показать ваши записи и подготовить сводку."
        return null
    }
    private fun fmt(n: Double) = String.format(Locale.forLanguageTag("ru-RU"), "%.1f", n)
    private fun date(t: Long) = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(t))
    private fun valid(row: Measurement) = row.value1.isFinite() && (row.value2?.isFinite() != false)
    fun summary(topic: DiaryTopic, days: Int, all: List<Measurement>): String {
        val label = when(topic) {
            DiaryTopic.PRESSURE -> "Давление"
            DiaryTopic.PULSE -> "Пульс"
            DiaryTopic.WEIGHT -> "Вес"
            DiaryTopic.SLEEP -> "Сон"
            DiaryTopic.WAIST -> "Талия"
            else -> return "Выберите показатель дневника."
        }
        val span = days.coerceIn(1,3650) * day
        val validRows = all.filter { it.type.equals(label,true) && valid(it) && (topic != DiaryTopic.PRESSURE || it.value2 != null) && it.measuredAt <= now }
        val recent = validRows.filter { it.measuredAt > now-span }.sortedBy { it.measuredAt }
        val prior = validRows.filter { it.measuredAt > now-2*span && it.measuredAt <= now-span }
        if(recent.isEmpty()) return "$label · $days дн.\nНет записей за этот период."
        val units = recent.map { it.unit }.distinct()
        val latest = recent.last()
        if(units.size != 1) return "$label · $days дн.\nЗаписи имеют разные единицы измерения. Сравнение не выполняется."
        fun mean(rows: List<Measurement>) = fmt(rows.map { it.value1 }.average()) + if(topic==DiaryTopic.PRESSURE) "/" + fmt(rows.mapNotNull { it.value2 }.average()) else ""
        val compatible = prior.filter { it.unit == units.single() }
        return buildString {
            append("$label · $days дн.\nЗаписей: ").append(recent.size)
            append("\nСреднее: ").append(mean(recent)).append(" ").append(units.single())
            append("\nПоследнее: ").append(fmt(latest.value1))
            latest.value2?.let { append("/").append(fmt(it)) }
            append(" ").append(latest.unit).append(" · ").append(date(latest.measuredAt))
            if(compatible.isNotEmpty()) {
                append("\nПредыдущие $days дн.: ").append(mean(compatible)).append(" ").append(units.single()).append(" (").append(compatible.size).append(" записей)")
                if(recent.size>=3 && compatible.size>=3) {
                    append("\nРазница средних: ").append(fmt(recent.map { it.value1 }.average()-compatible.map { it.value1 }.average()))
                    if(topic==DiaryTopic.PRESSURE) append("/").append(fmt(recent.mapNotNull { it.value2 }.average()-compatible.mapNotNull { it.value2 }.average()))
                    append(" ").append(units.single())
                } else append("\nМало записей для сравнения.")
            } else append("\nЗа предыдущий период нет сопоставимых записей.")
        }
    }
}
