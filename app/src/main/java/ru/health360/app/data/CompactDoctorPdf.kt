package ru.health360.app.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import ru.health360.app.BackupPayload
import ru.health360.app.R
import ru.health360.app.RussianText
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Compact A4 renderer. Plan pages before painting so every footer has its final page count. */
internal object CompactDoctorPdf {
    private const val left = 28f
    private const val right = 567f
    private const val top = 27f
    private const val bottom = 790f
    private const val gap = 16f
    private const val col = (right - left - gap) / 2f
    private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

    private data class Cell(val layout: StaticLayout, val x: Float, val from: Int = 0, val to: Int = layout.lineCount) {
        val height: Int get() = if (from >= to) 0 else layout.getLineBottom(to-1) - layout.getLineTop(from)
    }
    private data class Band(val cells: List<Cell>, val padding: Float = 2f, val rule: Boolean = false) {
        val height: Float get() = (cells.maxOfOrNull { it.height } ?: 0) + padding
    }
    private data class Placed(val band: Band, val y: Float, val x: Float, val width: Float)
    private data class Page(val items: MutableList<Placed> = mutableListOf(), var logoX: Float? = null, var separator: Pair<Float,Float>? = null)

    private fun paint(size: Float, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = size
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun cell(text: CharSequence, width: Float, x: Float = 0f, size: Float = 10.5f, bold: Boolean = false): Cell {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint(size,bold), width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(0f,1f).build()
        return Cell(layout,x)
    }
    private fun line(text: CharSequence, width: Float = col, size: Float = 10.5f, bold: Boolean = false, padding: Float = 2f) =
        Band(listOf(cell(text,width,size=size,bold=bold)),padding)

    private fun vital(value: Double?, rule: ReportThresholds): SpannableString {
        val text = SpannableString(value?.let(HealthValueFormat::vital) ?: "—")
        if (rule.emphasize(value)) text.setSpan(StyleSpan(Typeface.BOLD),0,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }
    private fun pressure(row: Measurement): SpannableString {
        val a = HealthValueFormat.vital(row.value1)
        val b = row.value2?.let(HealthValueFormat::vital) ?: "—"
        val text = SpannableString("$a/$b")
        if (ReportThresholds.SYSTOLIC.emphasize(row.value1)) text.setSpan(StyleSpan(Typeface.BOLD),0,a.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (ReportThresholds.DIASTOLIC.emphasize(row.value2)) text.setSpan(StyleSpan(Typeface.BOLD),a.length+1,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    private fun measurementBands(event: ReportMeasurements.Event, zone: ZoneId): List<Band> {
        val row = event.measurement
        val time = Instant.ofEpochMilli(row.measuredAt).atZone(zone).format(timeFormat)
        val bp = row.takeIf { it.type == "Давление" && it.unit == "мм рт. ст." && it.value2 != null }
        val pulse = (event.linkedPulse ?: row.takeIf { it.type == "Пульс" })?.takeIf { it.unit == "уд/мин" }
        return buildList {
            add(Band(listOf(cell(time,42f),cell(bp?.let(::pressure) ?: "—",104f,48f),
                cell(pulse?.let { vital(it.value1,ReportThresholds.PULSE) } ?: "—",col-160f,160f)),1f))
            if (bp == null && (pulse == null || pulse !== row)) {
                add(line("${row.type}: ${row.value1}${row.value2?.let { "/$it" }.orEmpty()} ${row.unit}"))
            }
            event.linkedPulse?.takeIf { pulse == null }?.let { add(line("Пульс: ${it.value1} ${it.unit}")) }
            row.note.takeUnless { it.isBlank() || (row.type=="Пульс" && it==ReportMeasurements.linkedPulseNote) }?.let { add(line(it)) }
        }
    }

    /** Shared schedule rows preserve legacy text and explicitly entered per-time doses. */
    private fun medicationBands(meds: List<Medicine>, width: Float): List<Band> {
        val widths = listOf(width*.32f,width*.19f,width*.14f,width*.35f)
        fun table(values: List<String>, bold: Boolean = false): Band {
            var x = 0f
            return Band(values.mapIndexed { i, value ->
                cell(value,(widths[i]-4f).coerceAtLeast(1f),x,10f,bold).also { x += widths[i] }
            },3f,true)
        }
        return buildList {
            add(line("Принимаемые препараты",width,11f,true,4f))
            add(table(listOf("Препарат","Доза","Время","Кратность / схема"),true))
            if (meds.isEmpty()) add(line("Нет активных препаратов.",width,10f))
            meds.flatMap(MedicationSchedules::reportRows).forEach { med ->
                add(table(listOf(med.name,med.dose,med.time,med.frequency)))
                if (med.comment.isNotBlank()) add(line(med.comment,width,10f))
            }
        }
    }

    private fun height(bands: List<Band>) = bands.sumOf { it.height.toDouble() }.toFloat()

    /** Split only at wrapped text-line boundaries. Each column's text remains in its own cell. */
    private fun split(band: Band, space: Float): Pair<Band,Band?>? {
        if (band.height <= space) return band to null
        val capacity = space-band.padding
        if (capacity <= 0f) return null
        val ends = band.cells.map { c ->
            var end = c.from
            while (end < c.to && c.layout.getLineBottom(end)-c.layout.getLineTop(c.from) <= capacity) end++
            end
        }
        if (band.cells.indices.any { i -> band.cells[i].from < band.cells[i].to && ends[i]==band.cells[i].from }) return null
        val first = band.copy(cells=band.cells.mapIndexed { i,c -> c.copy(to=ends[i]) },rule=false)
        val rest = band.copy(cells=band.cells.mapIndexed { i,c -> c.copy(from=ends[i]) })
        return first to rest.takeIf { it.cells.any { c -> c.from<c.to } }
    }

    fun write(context: Context, payload: BackupPayload, days: Int, now: Long, includeMeds: Boolean, zone: ZoneId, output: OutputStream): Int {
        require(days in setOf(0,7,14,30,90,365))
        val current = Instant.ofEpochMilli(now).atZone(zone)
        val start = if (days==0) 0L else current.toLocalDate().minusDays(days.toLong()-1).atStartOfDay(zone).toInstant().toEpochMilli()
        val records = payload.measurements.filter { it.measuredAt in start..now }
        val events = ReportMeasurements.events(records)
        val groups = events.groupBy { Instant.ofEpochMilli(it.measurement.measuredAt).atZone(zone).toLocalDate() }.toSortedMap()
        val meds = if (includeMeds) payload.medicines.filter { it.active }.sortedBy { it.name } else emptyList()
        val pages = mutableListOf<Page>()
        fun newPage() = Page().also { pages += it }
        fun place(page: Page, bands: List<Band>, x: Float, y: Float, width: Float): Float {
            var at=y
            bands.forEach { page.items += Placed(it,at,x,width); at+=it.height }
            return at
        }
        var page = newPage()
        val title = line("МОЁ ЗДОРОВЬЕ",right-left,16f,true,3f)
        page.logoX = left + paint(16f,true).measureText("МОЁ ЗДОРОВЬЕ") + 5f
        var y = place(page,listOf(title,line("Отчёт для врача",right-left,13f,true),
            line("Сформирован: ${current.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))}",right-left,10f),
            line(if(days==0) "Период: вся история по ${current.toLocalDate().format(dateFormat)}" else
                "Период: ${current.toLocalDate().minusDays(days.toLong()-1).format(dateFormat)} — ${current.toLocalDate().format(dateFormat)}",right-left,10f),
            line("Версия 2.1.0",right-left,9f)),left,top,right-left)+8f
        val summary = buildList {
            add(line("Сводка",col,11f,true))
            val bp = records.filter { it.type=="Давление" && it.unit=="мм рт. ст." && PersonalAnalytics.valid(it) }
            val pulse = records.filter { it.type=="Пульс" && it.unit=="уд/мин" && PersonalAnalytics.valid(it) }
            add(line(RussianText.quantity(context, R.plurals.events, events.size) + " · " + RussianText.quantity(context, R.plurals.measurements, bp.size) + " АД"))
            if (bp.isNotEmpty()) {
                add(line("${HealthValueFormat.vital(bp.map { it.value1 }.average())}/${HealthValueFormat.vital(bp.map { it.value2!! }.average())} мм рт. ст.",col,16f,true))
                PressureStats.byTimeOfDay(bp,zone).forEach {
                    add(line("${it.label}: ${HealthValueFormat.vital(it.systolic)}/${HealthValueFormat.vital(it.diastolic)} (n=${it.count})",col,10f))
                }
            }
            if (pulse.isNotEmpty()) add(line("Пульс: ${HealthValueFormat.vital(pulse.map { it.value1 }.average())} уд/мин (n=${pulse.size})",col,12f,true))
            if (records.isEmpty()) add(line("Нет записей за выбранный период."))
        }
        val medBlock = if (includeMeds) medicationBands(meds,col) else emptyList()
        val repeatMeds = medBlock.isNotEmpty() && height(medBlock) <= 235f
        val summaryEnd = place(page,summary,left,y,col)
        if (repeatMeds) {
            val medEnd = place(page,medBlock,left+col+gap,y,col)
            page.separator = y to maxOf(summaryEnd,medEnd)
            y = maxOf(summaryEnd,medEnd)+10f
        } else {
            y = summaryEnd+8f
            if (includeMeds) {
                val full = medicationBands(meds,right-left)
                for (band in full) {
                    var rest: Band? = band
                    while(rest != null) {
                        val piece = split(rest,bottom-y)
                        if (piece == null) { page=newPage(); y=top; continue }
                        y=place(page,listOf(piece.first),left,y,right-left)
                        rest=piece.second
                        if(rest!=null) { page=newPage(); y=top }
                    }
                }
                y+=10f
            }
        }
        var column=0
        var columnTop=y
        var at=y
        var firstDate: LocalDate?=null
        var lastDate: LocalDate?=null
        var rangeIndex: Int?=null
        fun x() = left+column*(col+gap)
        fun finishColumn() {
            val index=rangeIndex
            if(index!=null && firstDate!=null && lastDate!=null) {
                val old=page.items[index]
                val range=firstDate!!.format(dateFormat)+if(firstDate==lastDate) "" else " — "+lastDate!!.format(dateFormat)
                page.items[index]=old.copy(band=line(range,col,10f,true))
            }
            rangeIndex=null; firstDate=null; lastDate=null
        }
        fun advance() {
            finishColumn()
            if(column==0) { column=1; at=columnTop }
            else {
                page=newPage(); column=0; columnTop=top
                if(repeatMeds) columnTop=place(page,medBlock,left+col+gap,top,col)+10f
                at=columnTop
            }
        }
        fun header(day: LocalDate) {
            if(rangeIndex!=null) return
            firstDate=day; lastDate=day
            rangeIndex=page.items.size
            at=place(page,listOf(line(day.format(dateFormat),col,10f,true),Band(listOf(
                cell("Время",42f,bold=true,size=9f),cell("АД, мм рт. ст.",104f,48f,9f,true),
                cell("Пульс, уд/мин",col-160f,160f,9f,true)),3f,true)),x(),at,col)
        }
        val headerHeight=40f
        for ((day,dayEvents) in groups) {
            val dateBand=Band(listOf(cell(day.format(dateFormat),col,bold=true)),2f,true)
            val bands=dayEvents.flatMap { measurementBands(it,zone) }
            val groupHeight=dateBand.height+height(bands)
            val possible=bottom-top-(if(repeatMeds)height(medBlock)+10f else 0f)-headerHeight
            while (true) {
                val requiredHeader=if(rangeIndex==null)headerHeight else 0f
                if ((groupHeight<=possible && at+requiredHeader+groupHeight>bottom) ||
                    at+requiredHeader+dateBand.height+20f>bottom) advance() else break
            }
            header(day); lastDate=day
            at=place(page,listOf(dateBand),x(),at,col)
            for(band in bands) {
                var rest:Band?=band
                while(rest!=null) {
                    val piece=split(rest,bottom-at)
                    if(piece==null) {
                        advance(); header(day); lastDate=day
                        at=place(page,listOf(line(day.format(dateFormat)+" · продолжение",col,10f,true)),x(),at,col)
                        continue
                    }
                    at=place(page,listOf(piece.first),x(),at,col)
                    rest=piece.second
                    if(rest!=null) {
                        advance(); header(day); lastDate=day
                        at=place(page,listOf(line(day.format(dateFormat)+" · продолжение",col,10f,true)),x(),at,col)
                    }
                }
            }
        }
        finishColumn()
        if(groups.isEmpty() && at+20f<bottom) place(page,listOf(line("Измерения отсутствуют.",col)),left,at,col)

        val pdf=PdfDocument()
        val footer=paint(9f)
        val rule=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.LTGRAY; strokeWidth=.45f }
        try {
            pages.forEachIndexed { index, plan ->
                val p=pdf.startPage(PdfDocument.PageInfo.Builder(595,842,index+1).create())
                try {
                    val canvas:Canvas=p.canvas
                    plan.logoX?.let { logoX ->
                        context.getDrawable(R.drawable.ic_launcher_foreground)?.mutate()?.let { icon ->
                            icon.setBounds(logoX.toInt(),top.toInt()-3,logoX.toInt()+24,top.toInt()+21)
                            icon.draw(canvas)
                        }
                    }
                    plan.separator?.let { canvas.drawLine(left+col+gap/2,it.first,left+col+gap/2,it.second,rule) }
                    plan.items.forEach { placement ->
                        placement.band.cells.forEach { c ->
                            if(c.from<c.to) {
                                canvas.save()
                                val cx=placement.x+c.x
                                canvas.clipRect(cx,placement.y,cx+c.layout.width,placement.y+c.height)
                                canvas.translate(cx,placement.y-c.layout.getLineTop(c.from))
                                c.layout.draw(canvas); canvas.restore()
                            }
                        }
                        if(placement.band.rule) canvas.drawLine(placement.x,placement.y+placement.band.height-1,placement.x+placement.width,placement.y+placement.band.height-1,rule)
                    }
                    canvas.drawText("Отчёт не является медицинским заключением",left,816f,footer)
                    val pageNumber="${index+1} / ${pages.size}"
                    canvas.drawText(pageNumber,right-footer.measureText(pageNumber),816f,footer)
                } finally { pdf.finishPage(p) }
            }
            pdf.writeTo(output)
        } finally { pdf.close() }
        return pages.size
    }
}
