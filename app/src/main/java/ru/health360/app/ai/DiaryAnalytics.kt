package ru.health360.app.ai

import ru.health360.app.data.Measurement
import ru.health360.app.data.HealthValueFormat
import java.util.Locale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal enum class DiaryTopic { PRESSURE, PULSE, WEIGHT, SLEEP, WAIST, MEDICINES, ALL, UNKNOWN }
internal data class DiaryQuery(val topic: DiaryTopic, val days: Int, val calendarOffset: Int? = null)
internal data class DiaryWindow(val current: LongRange, val prior: LongRange, val label: String, val priorLabel: String)
internal class DiaryAnalytics(private val now: Long = System.currentTimeMillis(), private val zone: ZoneId = ZoneId.systemDefault()) {
    private val day = 86_400_000L
    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ё', 'е')
    fun parse(question: String, previous: DiaryQuery? = null): DiaryQuery {
        val q = normalize(question)
        val numericPeriod = Regex("""(?<![а-яa-z0-9])(\d{1,4})\s*(дней|дня|день|суток|сутки|неделю|недели|недель|месяц(?:а|ев)?|год(?:а|ов)?|лет)(?![а-яa-z])""").find(q)
        val explicitDays = numericPeriod?.let { match ->
            val count = match.groupValues[1].toInt()
            val unit = match.groupValues[2]
            val multiplier = when {
                unit.startsWith("недел") -> 7
                unit.startsWith("месяц") -> 30
                unit.startsWith("год") || unit == "лет" -> 365
                else -> 1
            }
            (count * multiplier).coerceIn(1,3650)
        } ?: when {
            "сутки" in q -> 1
            "две недели" in q -> 14
            "три недели" in q -> 21
            "недел" in q -> 7
            "квартал" in q -> 90
            "месяц" in q -> 30
            Regex("""(?<![а-яa-z])год(?![а-яa-z])""").containsMatchIn(q) -> 365
            else -> null
        }
        val offset = when {
            "позавчера" in q -> 2
            "вчера" in q -> 1
            "сегодня" in q -> 0
            explicitDays != null -> null
            else -> previous?.calendarOffset
        }
        val days = if (offset != null) 1 else explicitDays ?: previous?.days ?: 30
        val topic = when {
            listOf("отчет","сводк","все показател","общий обзор").any(q::contains) -> DiaryTopic.ALL
            listOf("давлен","систол","диастол").any(q::contains) || Regex("""(?<![а-яa-z])ад(?![а-яa-z])""").containsMatchIn(q) -> DiaryTopic.PRESSURE
            listOf("пульс","чсс","сердцебиен","частот сокращен","частот сердечных сокращен").any(q::contains) -> DiaryTopic.PULSE
            listOf("вес","масс","взвеш","весил","весила","похудел","поправил").any(q::contains) -> DiaryTopic.WEIGHT
            listOf("тали","обхват живота","окружност живота","объем живота").any(q::contains) -> DiaryTopic.WAIST
            listOf("сон","сна","спал","сплю","спала","высыпал").any(q::contains) -> DiaryTopic.SLEEP
            listOf("лекарств","препарат","таблет","прием").any(q::contains) -> DiaryTopic.MEDICINES
            q.matches(Regex("""^(а\s+)?(за|покажи за|сравни за|и за)\s+.*""")) || q.matches(Regex("""^(а\s+)?(сегодня|вчера|позавчера|за сегодня|за вчера|за позавчера|за неделю|за месяц)\??$""")) -> previous?.topic ?: DiaryTopic.UNKNOWN
            else -> DiaryTopic.UNKNOWN
        }
        return DiaryQuery(topic, days, offset)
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
    private fun date(t: Long) = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(zone).format(Instant.ofEpochMilli(t))
    private fun valid(row: Measurement) = row.value1.isFinite() && (row.value2?.isFinite() != false)
    fun window(query: DiaryQuery): DiaryWindow {
        val offset = query.calendarOffset
        if (offset != null && offset in 0..2) {
            val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(offset.toLong())
            fun start(d: java.time.LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
            val lower = start(date)
            val upper = minOf(now, start(date.plusDays(1)) - 1)
            val previous = start(date.minusDays(1))..(lower - 1)
            return DiaryWindow(lower..upper, previous, listOf("Сегодня", "Вчера", "Позавчера")[offset],
                listOf("Вчера", "Позавчера", "Предыдущий календарный день")[offset])
        }
        val days = query.days.coerceIn(1,3650)
        val span = days * day
        return DiaryWindow((now-span+1)..now,(now-2*span+1)..(now-span),"$days дн.","Предыдущие $days дн.")
    }
    fun summary(topic: DiaryTopic, days: Int, all: List<Measurement>): String = summary(DiaryQuery(topic,days),all)
    fun summary(query: DiaryQuery, all: List<Measurement>): String {
        val topic = query.topic
        val window = window(query)
        val label = when(topic) {
            DiaryTopic.PRESSURE -> "Давление"
            DiaryTopic.PULSE -> "Пульс"
            DiaryTopic.WEIGHT -> "Вес"
            DiaryTopic.SLEEP -> "Сон"
            DiaryTopic.WAIST -> "Талия"
            else -> return "Выберите показатель дневника."
        }
        val validRows = all.filter { it.type.equals(label,true) && valid(it) && (topic != DiaryTopic.PRESSURE || it.value2 != null) && it.measuredAt <= now }
        val recent = validRows.filter { it.measuredAt in window.current }.sortedBy { it.measuredAt }
        val prior = validRows.filter { it.measuredAt in window.prior }
        if(recent.isEmpty()) return "$label · ${window.label}\nНет записей за этот период."
        val units = recent.map { it.unit }.distinct()
        val latest = recent.last()
        if(units.size != 1) return "$label · ${window.label}\nЗаписи имеют разные единицы измерения. Сравнение не выполняется."
        fun display(value: Double) = if (topic == DiaryTopic.PRESSURE || topic == DiaryTopic.PULSE) HealthValueFormat.vital(value) else fmt(value)
        fun mean(rows: List<Measurement>) = display(rows.map { it.value1 }.average()) + if(topic==DiaryTopic.PRESSURE) "/" + display(rows.mapNotNull { it.value2 }.average()) else ""
        val compatible = prior.filter { it.unit == units.single() }
        return buildString {
            append("$label · ${window.label}\nЗаписей: ").append(recent.size)
            append("\nСреднее: ").append(mean(recent)).append(" ").append(units.single())
            append("\nПоследнее: ").append(display(latest.value1))
            latest.value2?.let { append("/").append(display(it)) }
            append(" ").append(latest.unit).append(" · ").append(date(latest.measuredAt))
            if(compatible.isNotEmpty()) {
                append("\n${window.priorLabel}: ").append(mean(compatible)).append(" ").append(units.single()).append(" (").append(compatible.size).append(" записей)")
                if(recent.size>=3 && compatible.size>=3) {
                    append("\nРазница средних: ").append(display(recent.map { it.value1 }.average()-compatible.map { it.value1 }.average()))
                    if(topic==DiaryTopic.PRESSURE) append("/").append(display(recent.mapNotNull { it.value2 }.average()-compatible.mapNotNull { it.value2 }.average()))
                    append(" ").append(units.single())
                } else append("\nМало записей для сравнения.")
            } else append("\nЗа предыдущий период нет сопоставимых записей.")
        }
    }
}
