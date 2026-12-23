package ru.health360.app.data

import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import ru.health360.app.BackupPayload
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

internal enum class ReportFormat(val label:String,val extension:String,val mime:String) {
    PDF("PDF","pdf","application/pdf"),
    XLSX("Excel","xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("CSV","csv","text/csv")
}

internal data class PreparedReport(
    val file: File,
    val format: ReportFormat,
    val period: String,
    val events: Int,
    val pages: Int?
) {
    val name: String get() = file.name
    fun uri(context: Context) = FileProvider.getUriForFile(context,context.packageName+".reports",file)
    fun share(context: Context) {
        val uri = uri(context)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("Медицинский отчёт",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent,"Отправить отчёт"))
    }
    fun openExternal(context: Context) {
        val uri = uri(context)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri,format.mime)
            clipData = ClipData.newRawUri("Медицинский отчёт",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
    /** Return the PDF generated from the same immutable data and period, never a new diary snapshot. */
    fun printableCopy(): PreparedReport? {
        if (format == ReportFormat.PDF) return this
        val pdf = File(file.parentFile, file.nameWithoutExtension + ".pdf")
        if (!pdf.isFile || pdf.length() == 0L) return null
        return runCatching {
            // Android may expose the same private cache under /data/user/0 and /data/data.
            // Normalize the directory, but reject a companion redirected to any other path.
            val expected = File(requireNotNull(file.parentFile).canonicalFile, pdf.name)
            require(pdf.canonicalFile == expected)
            val pages = android.graphics.pdf.PdfRenderer(
                ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
            ).use { it.pageCount }
            require(pages > 0)
            PreparedReport(pdf, ReportFormat.PDF, period, events, pages)
        }.getOrNull()
    }

    fun print(context: Context) {
        require(format==ReportFormat.PDF)
        val manager=context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        manager.print("Моё здоровье — отчёт",ReportPrintAdapter(this),
            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
    }
}

internal object ReportPreparation {
    private const val lifetime = 48 * 60 * 60 * 1000L
    // Persist only the private cache reference and display metadata, not medical records.
    fun saveReference(report: PreparedReport): android.os.Bundle = android.os.Bundle().apply {
        putString("directory", report.file.parentFile?.name)
        putString("name", report.name)
        putString("format", report.format.name)
        putString("period", report.period)
        putInt("events", report.events)
        putInt("pages", report.pages ?: -1)
    }

    fun restoreReference(context: Context, state: android.os.Bundle): PreparedReport? = runCatching {
        val directory = requireNotNull(state.getString("directory"))
        require(UUID.fromString(directory).toString() == directory)
        val name = requireNotNull(state.getString("name"))
        val format = ReportFormat.valueOf(requireNotNull(state.getString("format")))
        require(name.matches(Regex("moe-zdorovie-[0-9]{4}-[0-9]{2}-[0-9]{2}-(all|7|14|30|90|365)\\." + format.extension)))
        val root = File(context.cacheDir, "reports").canonicalFile
        val folder = File(root, directory)
        val file = File(folder, name)
        require(folder.canonicalFile == folder && file.canonicalFile == file)
        require(file.isFile && file.length() > 0L)
        require(System.currentTimeMillis() - folder.lastModified() <= lifetime)
        val events = state.getInt("events", -1)
        val pages = state.getInt("pages", -1)
        require(events >= 0 && (if (format == ReportFormat.PDF) pages > 0 else pages == -1))
        PreparedReport(file, format, requireNotNull(state.getString("period")), events, pages.takeIf { it > 0 })
    }.getOrNull()

    fun prune(context: Context, now: Long = System.currentTimeMillis()) {
        val directory = File(context.cacheDir,"reports")
        directory.listFiles()?.filter { it.isDirectory && now-it.lastModified()>lifetime }?.forEach { it.deleteRecursively() }
    }
    fun create(context: Context,payload: BackupPayload,days:Int,now:Long,includeMeds:Boolean,format:ReportFormat,zone:ZoneId):PreparedReport {
        require(days in setOf(0,7,14,30,90,365))
        prune(context,now)
        val date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start=if(days==0)0L else date.minusDays(days.toLong()-1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows=payload.measurements.filter { it.measuredAt in start..now }.sortedBy { it.measuredAt }
        val period=if(days==0) "Вся история по ${date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}" else
            "${date.minusDays(days.toLong()-1).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))} — ${date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))}"
        val directory=File(File(context.cacheDir,"reports"),UUID.randomUUID().toString())
        check(directory.mkdirs()) { "Не удалось создать временную папку" }
        val file=File(directory,"moe-zdorovie-$date-${if(days==0)"all" else days}.${format.extension}")
        try {
            var pages:Int?=null
            file.outputStream().use { out ->
                when(format) {
                    ReportFormat.PDF -> pages=CompactDoctorPdf.write(context,payload,days,now,includeMeds,zone,out)
                    ReportFormat.XLSX -> XlsxReport.write(payload,days,now,includeMeds,zone,out)
                    ReportFormat.CSV -> {
                        out.write(byteArrayOf(0xEF.toByte(),0xBB.toByte(),0xBF.toByte()))
                        out.writer(Charsets.UTF_8).apply {
                            append("Дата и время;Показатель;Значение 1;Значение 2;Единица;Заметка\r\n")
                            rows.forEach { row ->
                                val fields=listOf(Instant.ofEpochMilli(row.measuredAt).atZone(zone).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")),
                                    row.type,row.value1.toString().replace('.',','),row.value2?.toString()?.replace('.',',').orEmpty(),row.unit,row.note)
                                append(fields.mapIndexed { i,field -> CsvFields.escape(field,spreadsheetSafe=i !in 2..3) }.joinToString(";")).append("\r\n")
                            }
                            flush()
                        }
                    }
                }
            }
            check(file.length()>0L)
            // Prepare the optional printable PDF from exactly the same data, time and filters.
            // A PDF generation error must not prevent a valid CSV/XLSX export.
            if (format != ReportFormat.PDF) {
                val companion = File(directory, file.nameWithoutExtension + ".pdf")
                try {
                    val count = companion.outputStream().use { out ->
                        CompactDoctorPdf.write(context, payload, days, now, includeMeds, zone, out)
                    }
                    check(count > 0 && companion.length() > 0L)
                } catch (_: Exception) {
                    companion.delete()
                }
            }
            directory.setLastModified(System.currentTimeMillis())
            return PreparedReport(file,format,period,ReportMeasurements.events(rows).size,pages)
        } catch(e:Throwable) { directory.deleteRecursively(); throw e }
    }
}

/** Deliver the original PDF to Android's spooler, preserving pagination and formatting. */
private class ReportPrintAdapter(private val report:PreparedReport):PrintDocumentAdapter() {
    override fun onLayout(oldAttributes:PrintAttributes?,newAttributes:PrintAttributes?,cancellationSignal:CancellationSignal,
        callback:LayoutResultCallback,extras:android.os.Bundle?) {
        if(cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
        if(!report.file.isFile) { callback.onLayoutFailed("Отчёт недоступен"); return }
        callback.onLayoutFinished(PrintDocumentInfo.Builder(report.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(report.pages ?: PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(),oldAttributes!=newAttributes)
    }
    override fun onWrite(pages:Array<out PageRange>,destination:ParcelFileDescriptor,cancellationSignal:CancellationSignal,callback:WriteResultCallback) {
        // The spooler receives the complete original PDF, and handles the selected print range.
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                    report.file.inputStream().use { input ->
                        val buffer=ByteArray(65536)
                        while(!cancellationSignal.isCanceled) {
                            val n=input.read(buffer)
                            if(n<0)break
                            out.write(buffer,0,n)
                        }
                    }
                }
                if(cancellationSignal.isCanceled)callback.onWriteCancelled()
                else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch(_:Exception) {
                if(cancellationSignal.isCanceled)callback.onWriteCancelled() else callback.onWriteFailed("Не удалось передать PDF для печати")
            }
        }.start()
    }
}
