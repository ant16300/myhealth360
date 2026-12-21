package ru.health360.app.data

import ru.health360.app.BackupPayload
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Native OOXML export: no external links, macros, or third-party runtime. */
internal object XlsxReport {
    private const val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val packageRel = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private fun escape(s: String) = buildString {
        s.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\t', '\n', '\r' -> append(ch)
                else -> if (ch >= ' ' && ch != '\uFFFE' && ch != '\uFFFF') append(ch)
            }
        }
    }
    private fun text(cell: String, value: String, style: Int = 0) =
        """<c r="$cell" s="$style" t="inlineStr"><is><t xml:space="preserve">${escape(value)}</t></is></c>"""
    private fun number(cell: String, value: Double?, style: Int = 0): String =
        if (value != null && value.isFinite()) """<c r="$cell" s="$style"><v>$value</v></c>"""
        else """<c r="$cell" s="$style"/>"""
    private fun formula(cell: String, expression: String, cached: Double?): String =
        if (cached != null && cached.isFinite()) """<c r="$cell" s="3"><f>${escape(expression)}</f><v>$cached</v></c>"""
        else """<c r="$cell" s="3" t="str"><f>${escape(expression)}</f><v></v></c>"""
    private fun row(index: Int, cells: String) = """<row r="$index">$cells</row>"""
    private fun columns(widths: List<Int>) = "<cols>" + widths.mapIndexed { i, width ->
        """<col min="${i+1}" max="${i+1}" width="$width" customWidth="1"/>"""
    }.joinToString("") + "</cols>"
    private fun sheet(widths: List<Int>, rows: String, filter: String? = null, conditional: String = "") = buildString {
        append(xml).append("""<worksheet xmlns="$ns"><sheetViews><sheetView workbookViewId="0">""")
        if (filter != null) append("""<pane ySplit="3" topLeftCell="A4" activePane="bottomLeft" state="frozen"/>""")
        append("</sheetView></sheetViews>").append(columns(widths)).append("<sheetData>").append(rows).append("</sheetData>")
        filter?.let { append("""<autoFilter ref="$it"/>""") }
        // Keep the title and selected period readable without widening the data columns.
        val endColumn = ('A'.code + widths.size - 1).toChar()
        append("""<mergeCells count="2"><mergeCell ref="A1:${endColumn}1"/><mergeCell ref="A2:${endColumn}2"/></mergeCells>""")
        append(conditional).append("""<pageMargins left="0.35" right="0.35" top="0.5" bottom="0.5" header="0.2" footer="0.2"/>""")
        append("""<pageSetup paperSize="9" orientation="landscape"/></worksheet>""")
    }
    private fun header(labels: List<String>) = row(3, labels.mapIndexed { i, label ->
        text("${'A'+i}3", label, 1)
    }.joinToString(""))
    private data class ExportRow(val event: ReportMeasurements.Event, val zone: ZoneId) {
        val record = event.measurement
        val time = Instant.ofEpochMilli(record.measuredAt).atZone(zone)
        val day = time.toLocalDate()
        // Apply the same validity rules as the PDF summary. Preserve excluded
        // records in the other-value columns or linked-pulse note, not the averages.
        val bp = record.takeIf { it.type == "Давление" && it.unit == "мм рт. ст." && PersonalAnalytics.valid(it) }
        val pulse = (event.linkedPulse ?: record.takeIf { it.type == "Пульс" })
            ?.takeIf { it.unit == "уд/мин" && PersonalAnalytics.valid(it) }
        val other = record.takeIf { bp == null && (pulse == null || it !== pulse) }
        val extraPulse = event.linkedPulse?.takeIf { pulse == null }
        val period = when (time.hour) { in 5..11 -> "Утро"; in 12..17 -> "День"; in 18..23 -> "Вечер"; else -> "Ночь" }
        val notes = listOfNotNull(record.note.takeUnless { it.isBlank() || (record.type == "Пульс" && it == ReportMeasurements.linkedPulseNote) },
            extraPulse?.let { "Пульс: ${it.value1} ${it.unit}" }).joinToString("\n")
    }

    fun write(payload: BackupPayload, days: Int, now: Long, includeMeds: Boolean, zone: ZoneId, output: OutputStream) {
        require(days in setOf(0,7,14,30,90,365))
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = if (days == 0) 0L else date.minusDays(days.toLong()-1).atStartOfDay(zone).toInstant().toEpochMilli()
        val records = payload.measurements.filter { it.measuredAt in start..now }
        val data = ReportMeasurements.events(records).map { ExportRow(it, zone) }
        require(data.size <= 1_048_573) { "Слишком много строк для одного листа Excel" }
        val last = maxOf(4, data.size + 3)
        val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val period = if (days == 0) "Вся история по ${date.format(dateFormat)}" else "${date.minusDays(days.toLong()-1).format(dateFormat)} — ${date.format(dateFormat)}"
        val measures = buildString {
            append(row(1,text("A1","МОЁ ЗДОРОВЬЕ · Измерения",2)))
            append(row(2,text("A2",period)))
            append(header(listOf("Дата","Время","Верхнее АД","Нижнее АД","Пульс","Время суток","Другой показатель","Значение","Значение 2","Единица","Заметка")))
            var alternate = false
            data.forEachIndexed { index, item ->
                if(index > 0 && data[index-1].day != item.day) alternate = !alternate
                val n = index + 4
                val shade = if (alternate) 4 else 0
                val numeric = if (alternate) 7 else 3
                val dateStyle = if (alternate) 8 else 5
                val timeStyle = if (alternate) 9 else 6
                append(row(n, number("A$n",item.day.toEpochDay().toDouble()+25569.0,dateStyle) +
                    number("B$n",item.time.toLocalTime().toSecondOfDay()/86400.0,timeStyle) +
                    number("C$n",item.bp?.value1,numeric) + number("D$n",item.bp?.value2,numeric) +
                    number("E$n",item.pulse?.value1,numeric) + text("F$n",item.period,shade) +
                    text("G$n",item.other?.type.orEmpty(),shade) + number("H$n",item.other?.value1,shade) +
                    number("I$n",item.other?.value2,shade) + text("J$n",item.other?.unit.orEmpty(),shade) +
                    text("K$n",item.notes,shade)))
            }
        }
        val condition = ReportThresholds.entries.zip(listOf("C","D","E")).mapIndexed { index,(rule,col) ->
            """<conditionalFormatting sqref="${col}4:$col$last"><cfRule type="expression" dxfId="0" priority="${index+1}"><formula>${escape(rule.excelFormula(col+"4"))}</formula></cfRule></conditionalFormatting>"""
        }.joinToString("")
        val summary = buildString {
            append(row(1,text("A1","МОЁ ЗДОРОВЬЕ · Сводка",2)))
            append(row(2,text("A2",period)))
            append(header(listOf("Показатель","Значение","Единица","Количество")))
            val sheetName = "'Измерения'!"
            fun average(values: List<Double>) = values.takeIf { it.isNotEmpty() }?.average()
            var n = 4
            val specs = listOf(Triple("Среднее верхнее АД","C","мм рт. ст."),Triple("Среднее нижнее АД","D","мм рт. ст."),Triple("Средний пульс","E","уд/мин"))
            fun values(col: String, subset: List<ExportRow>): List<Double> = subset.mapNotNull { item ->
                when(col) { "C" -> item.bp?.value1; "D" -> item.bp?.value2; else -> item.pulse?.value1 }
            }.filter { it.isFinite() }
            specs.forEach { (label,col,unit) ->
                val range = "$sheetName${col}4:$col$last"
                val v = values(col,data)
                append(row(n,text("A$n",label)+formula("B$n","IF(COUNT($range)=0,\"\",AVERAGE($range))",average(v))+text("C$n",unit)+formula("D$n","COUNT($range)",v.size.toDouble())))
                n++
            }
            listOf("Утро","День","Вечер","Ночь").forEach { dayPart ->
                specs.take(2).forEach { (label,col,unit) ->
                    val range = "$sheetName${col}4:$col$last"
                    val partRange = "${sheetName}F4:F$last"
                    val v = values(col,data.filter { it.period == dayPart })
                    val count = "COUNTIFS($partRange,\"$dayPart\",$range,\"<>\")"
                    append(row(n,text("A$n","$dayPart · $label")+formula("B$n","IFERROR(AVERAGEIF($partRange,\"$dayPart\",$range),\"\")",average(v))+text("C$n",unit)+formula("D$n",count,v.size.toDouble())))
                    n++
                }
            }
            append(row(n,text("A$n","Событий измерения")+formula("B$n","COUNT('Измерения'!A4:A$last)",data.size.toDouble())))
            n++
            append(row(n,text("A$n","Версия приложения: 2.1.0")))
            n++
            append(row(n,text("A$n","Отчёт не является медицинским заключением")))
        }
        val active = if (includeMeds) payload.medicines.filter { it.active }.sortedBy { it.name } else emptyList()
        val medicationRows = active.flatMap(MedicationSchedules::reportRows)
        val meds = buildString {
            append(row(1,text("A1","МОЁ ЗДОРОВЬЕ · Препараты",2)))
            append(row(2,text("A2",if(includeMeds) "Текущий список" else "Список не включён по выбору пользователя")))
            append(header(listOf("Препарат","Разовая доза","Время","Кратность / схема","Комментарий")))
            medicationRows.forEachIndexed { i, m ->
                val n = i+4
                append(row(n,text("A$n",m.name)+text("B$n",m.dose)+text("C$n",m.time)+text("D$n",m.frequency)+text("E$n",m.comment)))
            }
        }
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(body.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            entry("[Content_Types].xml",xml+"""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>"""+(1..3).joinToString(""){"""<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""}+"</Types>")
            entry("_rels/.rels",xml+"""<Relationships xmlns="$packageRel"><Relationship Id="rId1" Type="$rel/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            entry("xl/workbook.xml",xml+"""<workbook xmlns="$ns" xmlns:r="$rel"><bookViews><workbookView/></bookViews><sheets><sheet name="Сводка" sheetId="1" r:id="rId1"/><sheet name="Препараты" sheetId="2" r:id="rId2"/><sheet name="Измерения" sheetId="3" r:id="rId3"/></sheets><calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>""")
            entry("xl/_rels/workbook.xml.rels",xml+"""<Relationships xmlns="$packageRel">"""+(1..3).joinToString(""){"""<Relationship Id="rId$it" Type="$rel/worksheet" Target="worksheets/sheet$it.xml"/>"""}+"""<Relationship Id="rId4" Type="$rel/styles" Target="styles.xml"/></Relationships>""")
            entry("xl/styles.xml",styles())
            entry("xl/worksheets/sheet1.xml",sheet(listOf(50,22,18,18),summary))
            entry("xl/worksheets/sheet2.xml",sheet(listOf(32,22,16,36,45),meds,"A3:E${maxOf(4,medicationRows.size+3)}"))
            entry("xl/worksheets/sheet3.xml",sheet(listOf(15,12,16,16,13,16,24,16,16,16,42),measures,"A3:K$last",condition))
        }
    }
    private fun styles() = xml+"""<styleSheet xmlns="$ns">
<numFmts count="2"><numFmt numFmtId="164" formatCode="dd.mm.yyyy"/><numFmt numFmtId="165" formatCode="hh:mm"/></numFmts>
<fonts count="3"><font><sz val="11"/><name val="Calibri"/></font><font><b/><color rgb="FF76E4CF"/><sz val="11"/><name val="Calibri"/></font><font><b/><color rgb="FF76E4CF"/><sz val="14"/><name val="Calibri"/></font></fonts>
<fills count="4"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF142327"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF0F7F5"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="10">"""+listOf(Triple(0,0,0),Triple(0,1,2),Triple(0,2,2),Triple(1,0,0),Triple(0,0,3),Triple(164,0,0),Triple(165,0,0),Triple(1,0,3),Triple(164,0,3),Triple(165,0,3)).joinToString(""){(num,font,fill)->"""<xf numFmtId="$num" fontId="$font" fillId="$fill" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="top" wrapText="1"/></xf>"""}+"""</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles><dxfs count="1"><dxf><font><b/></font></dxf></dxfs></styleSheet>"""
}
