package ru.health360.app.data

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import ru.health360.app.BackupPayload
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal object DoctorReport {
    data class Line(val text: String, val heading: Boolean = false, val emphasized: List<IntRange> = emptyList())
    fun build(payload: BackupPayload, days: Int, now: Long, includeMeds: Boolean, zone: ZoneId): List<Line> {
        require(days in setOf(0, 7, 14, 30, 90, 365))
        val current = Instant.ofEpochMilli(now).atZone(zone)
        val start = if (days == 0) 0L else current.toLocalDate().minusDays(days.toLong() - 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = payload.measurements.filter { it.measuredAt in start..now }.sortedBy { it.measuredAt }
        val events = ReportMeasurements.events(rows)
        val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        fun date(t: Long) = Instant.ofEpochMilli(t).atZone(zone).format(formatter)
        fun fmt(v: Double) = if (v % 1.0 == 0.0) String.format(Locale.ROOT, "%.0f", v) else String.format(Locale.forLanguageTag("ru"), "%.1f", v)
        fun value(m: Measurement): String {
            fun display(v: Double) = if (m.type == "Давление" || m.type == "Пульс") HealthValueFormat.vital(v) else fmt(v)
            return display(m.value1) + (m.value2?.let { "/" + display(it) } ?: "") + " " + m.unit
        }
        fun note(m: Measurement) = m.note.takeUnless { it.isBlank() || (m.type == "Пульс" && it == ReportMeasurements.linkedPulseNote) }
        return buildList {
            add(Line("Отчёт для врача", true))
            add(Line("Сформирован: " + date(now)))
            add(Line(if (days == 0) "Период: вся история до " + date(now) else "Период: " + date(start) + " — " + date(now)))
            add(Line("Событий измерения: ${events.size}"))
            add(Line("Измерений давления: ${rows.count { it.type == "Давление" && it.value2 != null }}"))
            val bp = rows.filter { it.type == "Давление" && it.value2 != null && it.value1.isFinite() && it.value2!!.isFinite() }
            if (bp.isNotEmpty()) {
                add(Line("Среднее давление: ${bp.map { it.value1 }.average().roundToInt()}/${bp.map { it.value2!! }.average().roundToInt()} мм рт. ст. (n=${bp.size})"))
                PressureStats.byTimeOfDay(bp, zone).forEach { add(Line("${it.label} (${it.hours}): ${it.systolic.roundToInt()}/${it.diastolic.roundToInt()} (n=${it.count})")) }
            }
            val pulse = rows.filter { it.type == "Пульс" && it.value1.isFinite() }
            if (pulse.isNotEmpty()) add(Line("Средний пульс: ${pulse.map { it.value1 }.average().roundToInt()} уд/мин (n=${pulse.size})"))
            add(Line("Измерения", true))
            if (rows.isEmpty()) add(Line("Нет записей за выбранный период."))
            events.forEach { event ->
                val m = event.measurement
                val emphasis = mutableListOf<IntRange>()
                val content = buildString {
                    fun appendVital(v: Double?, rule: ReportThresholds) {
                        val from = length
                        append(v?.let(HealthValueFormat::vital) ?: "—")
                        if (rule.emphasize(v)) emphasis += from until length
                    }
                    append(date(m.measuredAt)).append(" | ").append(m.type).append(": ")
                    when {
                        m.type == "Давление" && m.unit == "мм рт. ст." -> {
                            appendVital(m.value1, ReportThresholds.SYSTOLIC)
                            append("/")
                            appendVital(m.value2, ReportThresholds.DIASTOLIC)
                            append(" ").append(m.unit)
                        }
                        m.type == "Пульс" && m.unit == "уд/мин" -> {
                            appendVital(m.value1, ReportThresholds.PULSE)
                            append(" ").append(m.unit)
                        }
                        else -> append(value(m))
                    }
                    event.linkedPulse?.let {
                        append(" | Пульс: ")
                        if (it.unit == "уд/мин") {
                            appendVital(it.value1, ReportThresholds.PULSE)
                            append(" ").append(it.unit)
                        } else append(value(it))
                    }
                    note(m)?.let { append(" | ").append(it) }
                    event.linkedPulse?.let { pulse -> note(pulse)?.let { append(" | ").append(it) } }
                }
                add(Line(content, emphasized = emphasis))
            }
            if (includeMeds) {
                add(Line("Препараты — текущий список", true))
                val active = payload.medicines.filter { it.active }.sortedBy { it.name }
                if (active.isEmpty()) add(Line("Нет активных препаратов."))
                active.flatMap(MedicationSchedules::reportRows).forEach { med ->
                    add(Line(listOf(med.name, med.dose, med.time, med.frequency, med.comment)
                        .filter { it.isNotBlank() }.joinToString(" | ")))
                }
            }
            add(Line("Данные внесены пользователем. Отчёт не является медицинским заключением."))
        }
    }
    fun writePdf(lines: List<Line>, output: OutputStream) {
        val pdf = PdfDocument()
        val regular = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 11f; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
        val bold = TextPaint(regular).apply { textSize = 14f; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 10f }
        var pageNumber = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun finish() {
            page?.let { pdf.finishPage(it) }
            page = null
        }
        fun nextPage() {
            finish()
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNumber).create())
            page!!.canvas.drawText("МОЁ ЗДОРОВЬЕ", 40f, 27f, footer)
            page!!.canvas.drawText("Страница $pageNumber", 40f, 816f, footer)
            y = 47f
        }
        try {
            nextPage()
            lines.forEach { line ->
                val styled = SpannableString(line.text)
                line.emphasized.forEach { range ->
                    if (!range.isEmpty() && range.first >= 0 && range.last < styled.length)
                        styled.setSpan(StyleSpan(Typeface.BOLD), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val layout = StaticLayout.Builder.obtain(styled, 0, styled.length, if (line.heading) bold else regular, 515)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(2f, 1f).build()
                if (line.heading && y + layout.height + 28 > 790) nextPage()
                var from = 0
                while (from < layout.lineCount) {
                    val top = layout.getLineTop(from)
                    var to = from
                    while (to < layout.lineCount && y + layout.getLineBottom(to) - top <= 790f) to++
                    if (to == from) { nextPage(); continue }
                    val h = layout.getLineBottom(to - 1) - top
                    val canvas = page!!.canvas
                    canvas.save()
                    canvas.clipRect(40f, y, 555f, y + h)
                    canvas.translate(40f, y - top)
                    layout.draw(canvas)
                    canvas.restore()
                    y += h + 4f
                    from = to
                    if (from < layout.lineCount) nextPage()
                }
                if (line.heading) y += 3f
            }
            finish()
            pdf.writeTo(output)
        } finally {
            finish()
            pdf.close()
        }
    }
}
