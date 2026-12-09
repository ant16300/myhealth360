package ru.health360.app.data

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import ru.health360.app.BackupPayload
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal object DoctorReport {
    data class Line(val text: String, val heading: Boolean = false)
    fun build(payload: BackupPayload, days: Int, now: Long, includeMeds: Boolean, zone: ZoneId): List<Line> {
        require(days in setOf(0, 7, 14, 30, 90, 365))
        val current = Instant.ofEpochMilli(now).atZone(zone)
        val start = if (days == 0) 0L else current.toLocalDate().minusDays(days.toLong() - 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = payload.measurements.filter { it.measuredAt in start..now }.sortedByDescending { it.measuredAt }
        val intakes = payload.intakes.filter { it.takenAt in start..now }.sortedByDescending { it.takenAt }
        val formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        fun date(t: Long) = Instant.ofEpochMilli(t).atZone(zone).format(formatter)
        fun fmt(v: Double) = if (v % 1.0 == 0.0) String.format(Locale.ROOT, "%.0f", v) else String.format(Locale.forLanguageTag("ru"), "%.1f", v)
        fun value(m: Measurement) = fmt(m.value1) + (m.value2?.let { "/" + fmt(it) } ?: "") + " " + m.unit
        return buildList {
            add(Line("Отчёт для врача", true))
            add(Line("Сформирован: " + date(now)))
            add(Line(if (days == 0) "Период: вся история до " + date(now) else "Период: " + date(start) + " — " + date(now)))
            add(Line("Измерений: ${rows.size}"))
            val bp = rows.filter { it.type == "Давление" && it.value2 != null && it.value1.isFinite() && it.value2!!.isFinite() }
            if (bp.isNotEmpty()) {
                add(Line("Среднее давление: ${bp.map { it.value1 }.average().roundToInt()}/${bp.map { it.value2!! }.average().roundToInt()} мм рт. ст. (n=${bp.size})"))
                PressureStats.byTimeOfDay(bp, zone).forEach { add(Line("${it.label} (${it.hours}): ${it.systolic.roundToInt()}/${it.diastolic.roundToInt()} (n=${it.count})")) }
            }
            val pulse = rows.filter { it.type == "Пульс" && it.value1.isFinite() }
            if (pulse.isNotEmpty()) add(Line("Средний пульс: ${pulse.map { it.value1 }.average().roundToInt()} уд/мин (n=${pulse.size})"))
            add(Line("Измерения", true))
            if (rows.isEmpty()) add(Line("Нет записей за выбранный период."))
            rows.forEach { add(Line(date(it.measuredAt) + " | " + it.type + ": " + value(it) + if (it.note.isBlank()) "" else " | " + it.note)) }
            if (includeMeds) {
                add(Line("Препараты — текущий список", true))
                if (payload.medicines.isEmpty()) add(Line("Нет записей."))
                payload.medicines.sortedBy { it.name }.forEach { med ->
                    add(Line(listOf(med.name, med.dose, if (med.active) "активен" else "неактивен", med.schedule, med.instructions).filter { it.isNotBlank() }.joinToString(" | ")))
                }
                add(Line("Журнал приёма за период", true))
                if (intakes.isEmpty()) add(Line("Нет отметок за выбранный период."))
                intakes.forEach { add(Line(listOf(date(it.takenAt), it.medicineName, it.dose, it.note).filter { it.isNotBlank() }.joinToString(" | "))) }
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
                val layout = StaticLayout.Builder.obtain(line.text, 0, line.text.length, if (line.heading) bold else regular, 515)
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
