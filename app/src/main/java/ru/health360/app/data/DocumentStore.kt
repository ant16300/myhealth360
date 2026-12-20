package ru.health360.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** New documents are independent private copies; existing external links are preserved on upgrade. */
internal object DocumentStore {
    private const val maxBytes = 100L * 1024 * 1024
    private val extensions = mapOf("application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png",
        "image/webp" to "webp", "image/gif" to "gif", "image/bmp" to "bmp", "image/heic" to "heic",
        "image/heif" to "heif", "image/tiff" to "tif", "image/avif" to "avif", "image/*" to "img")

    suspend fun add(context: Context, dao: HealthDao, source: Uri, title: String? = null, note: String = ""): Long =
        withContext(Dispatchers.IO + NonCancellable) {
            require(source.scheme == "content") { "Выберите документ через системное окно" }
            val resolver = context.contentResolver
            val mime = resolver.getType(source)?.lowercase(java.util.Locale.ROOT) ?: error("Не удалось определить тип файла")
            val extension = extensions[mime] ?: error("Формат не поддерживается")
            val name = title ?: resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Медицинский документ"
            // Metadata is an optimization, not a trusted size limit. Some providers
            // omit SIZE or do not implement queries; always enforce the streamed cap.
            val declaredSize = try {
                resolver.query(source, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) cursor.getLong(index) else null
                }
            } catch (_: Exception) { null }
            require(declaredSize == null || declaredSize <= maxBytes) { "Размер файла превышает 100 МиБ" }
            val dir = File(context.filesDir, "restored_archive")
            require(dir.isDirectory || dir.mkdirs()) { "Не удалось создать архив" }
            val file = File(dir, UUID.randomUUID().toString() + "." + extension)
            try {
                val input = resolver.openInputStream(source) ?: error("Файл недоступен")
                var total = 0L
                input.use { from -> file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = from.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "Размер файла превышает 100 МиБ" }
                        out.write(buffer, 0, count)
                    }
                } }
                require(total > 0) { "Файл пуст" }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".archive", file)
                dao.addDocument(HealthDocument(title = name.trim().take(1024).ifBlank { "Медицинский документ" }, uri = uri.toString(), mimeType = mime, note = note))
            } catch (e: Exception) { file.delete(); throw e }
        }

    /** Persist only the explicitly reviewed, re-encoded image, not the original URI. */
    suspend fun addReviewedLab(context: Context, dao: HealthDao, source: File, title: String, note: String): Long =
        withContext(Dispatchers.IO + NonCancellable) {
            val root = File(context.cacheDir, "lab-preview").canonicalFile
            require(source.canonicalFile.parentFile == root && source.name.endsWith(".jpg") && source.isFile)
            require(source.length() in 1..maxBytes)
            val dir = File(context.filesDir, "restored_archive")
            require(dir.isDirectory || dir.mkdirs())
            val file = File(dir, UUID.randomUUID().toString() + ".jpg")
            try {
                source.copyTo(file, overwrite = false)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".archive", file)
                dao.addDocument(HealthDocument(title = title.trim().take(1024), uri = uri.toString(), mimeType = "image/jpeg", note = note))
            } catch (e: Exception) { file.delete(); throw e }
        }

    const val manualLabMime = "text/plain"

    /** Store explicitly entered text without a photograph. Replace the old copy only after the database update. */
    suspend fun saveManualLab(context: Context, dao: HealthDao, previous: HealthDocument?, title: String, results: String): Long =
        withContext(Dispatchers.IO + NonCancellable) {
            val name = title.trim()
            val note = results.trim()
            require(name.isNotEmpty() && name.length <= 1024 && note.isNotEmpty() && note.length <= 100_000)
            val authority = context.packageName + ".archive"
            if (previous != null) {
                val uri = Uri.parse(previous.uri)
                require(previous.mimeType == manualLabMime && uri.scheme == "content" && uri.authority == authority)
            }
            val dir = File(context.filesDir, "restored_archive")
            require(dir.isDirectory || dir.mkdirs()) { "Не удалось создать архив" }
            val file = File(dir, UUID.randomUUID().toString() + ".txt")
            val id = try {
                file.writeText(name + "\n\n" + note, Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(context, authority, file)
                val row = HealthDocument(id = previous?.id ?: 0L, title = name, uri = uri.toString(),
                    mimeType = manualLabMime, addedAt = previous?.addedAt ?: System.currentTimeMillis(), note = note)
                if (previous == null) dao.addDocument(row) else {
                    check(dao.updateDocument(row) == 1) { "Запись уже удалена" }
                    previous.id
                }
            } catch (e: Exception) { file.delete(); throw e }
            if (previous != null) ArchiveBackup.deleteOwned(context, previous.uri)
            id
        }
}
