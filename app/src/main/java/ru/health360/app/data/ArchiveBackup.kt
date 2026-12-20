package ru.health360.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import ru.health360.app.BackupPayload
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.UUID

data class BackupDocument(
    val title: String,
    val mimeType: String,
    val addedAt: Long,
    val note: String,
    val contentBase64: String
)

object ArchiveBackup {
    const val maxAttachmentBytes = 8 * 1024 * 1024
    private const val maxDocuments = 500
    private val mimeExtensions = mapOf(
        "application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png",
        "image/webp" to "webp", "image/gif" to "gif", "image/bmp" to "bmp",
        "image/heic" to "heic", "image/heif" to "heif", "image/tiff" to "tif",
        "image/avif" to "avif", "image/*" to "img", "application/octet-stream" to "bin", "text/plain" to "txt"
    )

    fun validate(documents: List<BackupDocument>) {
        require(documents.size <= maxDocuments) { "Слишком много документов" }
        var total = 0L
        documents.forEach { doc ->
            require(doc.title.isNotBlank() && doc.title.length <= 1024 && doc.note.length <= 1_000_000)
            require(doc.addedAt > 0 && doc.mimeType in mimeExtensions)
            require(doc.contentBase64.length <= ((maxAttachmentBytes + 2) / 3) * 4)
            val bytes = Base64.getDecoder().decode(doc.contentBase64)
            require(bytes.isNotEmpty())
            total += bytes.size
            require(total <= maxAttachmentBytes) { "Архив превышает 8 МиБ" }
        }
    }

    suspend fun capture(context: Context, documents: List<HealthDocument>): List<BackupDocument> =
        withContext(Dispatchers.IO) {
            require(documents.size <= maxDocuments) { "Слишком много документов" }
            var remaining = maxAttachmentBytes
            val result = documents.map { doc ->
                val uri = Uri.parse(doc.uri)
                require(uri.scheme == "content") { "Неподдерживаемая ссылка в архиве" }
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(out.size() + count <= remaining) { "Архив превышает 8 МиБ; выберите копию без вложений" }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                } ?: error("Один из документов недоступен")
                require(bytes.isNotEmpty()) { "Один из документов пуст" }
                remaining -= bytes.size
                BackupDocument(doc.title, doc.mimeType, doc.addedAt, doc.note, Base64.getEncoder().encodeToString(bytes))
            }
            validate(result)
            result
        }

    private fun directory(context: Context): File = File(context.filesDir, "restored_archive")
    private fun authority(context: Context) = context.packageName + ".archive"

    fun deleteOwned(context: Context, uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme != "content" || uri.authority != authority(context)) return
            val name = uri.lastPathSegment ?: return
            if (!name.matches(Regex("[0-9a-f-]{36}\\.[a-z0-9]+"))) return
            if (uri.pathSegments.size != 2 || uri.pathSegments.first() != "archive") return
            File(directory(context), name).delete()
        }
    }

    suspend fun restore(context: Context, dao: HealthDao, payload: BackupPayload) =
        withContext(Dispatchers.IO + NonCancellable) {
            val archive = payload.archive
            if (archive == null) {
                dao.replaceFullBackup(payload, null)
                return@withContext
            }
            validate(archive)
            val old = dao.exportDocuments()
            val dir = directory(context)
            require(dir.isDirectory || dir.mkdirs()) { "Не удалось создать каталог архива" }
            val staged = mutableListOf<File>()
            val rows = try {
                archive.map { doc ->
                    val file = File(dir, UUID.randomUUID().toString() + "." + mimeExtensions.getValue(doc.mimeType))
                    staged += file
                    file.outputStream().use { it.write(Base64.getDecoder().decode(doc.contentBase64)) }
                    val uri = FileProvider.getUriForFile(context, authority(context), file)
                    HealthDocument(title = doc.title, uri = uri.toString(), mimeType = doc.mimeType,
                        addedAt = doc.addedAt, note = doc.note)
                }.also { dao.replaceFullBackup(payload, it) }
            } catch (e: Exception) {
                staged.forEach { it.delete() }
                throw e
            }
            // Existing external originals are never removed.
            old.forEach { deleteOwned(context, it.uri) }
            check(rows.size == archive.size)
        }
}
