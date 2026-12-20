package ru.health360.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import ru.health360.app.BackupPayload
import java.io.*
import java.util.UUID

/** File contents are streamed; the database is changed only after authentication and confirmation. */
internal object StreamArchive {
    private const val maxTotal = 512L * 1024 * 1024
    private const val maxFile = 100L * 1024 * 1024
    private const val maxMetadata = 16 * 1024 * 1024
    private const val maxDocuments = 500
    private val extensions = mapOf("application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png",
        "image/webp" to "webp", "image/gif" to "gif", "image/bmp" to "bmp", "image/heic" to "heic",
        "image/heif" to "heif", "image/tiff" to "tif", "image/avif" to "avif", "image/*" to "img",
        "application/octet-stream" to "bin", "text/plain" to "txt")
    data class Metadata(val title: String, val mimeType: String, val addedAt: Long, val note: String)
    data class Staged(val metadata: Metadata, val file: File)
    data class Prepared(val payload: BackupPayload, val documents: List<Staged>?, val directory: File) {
        fun discard() { directory.deleteRecursively() }
    }
    suspend fun removeAbandonedStaging(context: Context) = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        context.cacheDir.listFiles()?.filter { it.isDirectory && it.name.matches(Regex("restore-[0-9a-f-]{36}")) && it.lastModified() < cutoff }
            ?.forEach { it.deleteRecursively() }
        Unit
    }
    private fun validate(m: Metadata) {
        require(m.title.isNotBlank() && m.title.length <= 1024 && m.note.length <= 1_000_000)
        require(m.addedAt > 0 && m.mimeType in extensions)
    }
    private fun putText(out: DataOutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxMetadata)
        out.writeInt(bytes.size); out.write(bytes)
    }
    private fun getText(input: DataInputStream): String {
        val size = input.readInt()
        require(size in 1..maxMetadata)
        val bytes = ByteArray(size); input.readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }
    suspend fun export(context: Context, uri: Uri, payload: BackupPayload, documents: List<HealthDocument>?, password: String) =
        withContext(Dispatchers.IO) {
            require(documents == null || documents.size <= maxDocuments)
            val target = context.contentResolver.openOutputStream(uri, "wt") ?: error("Не удалось открыть файл")
            target.use { output ->
                ChunkCipher.encrypt(output, password) { encrypted ->
                    val out = DataOutputStream(encrypted)
                    putText(out, Gson().toJson(payload.copy(formatVersion = 1, archive = null)))
                    out.writeInt(documents?.size ?: -1)
                    var total = 0L
                    documents?.forEach { doc ->
                        val meta = Metadata(doc.title, doc.mimeType, doc.addedAt, doc.note)
                        validate(meta); putText(out, Gson().toJson(meta))
                        val sourceUri = Uri.parse(doc.uri)
                        require(sourceUri.scheme == "content")
                        val source = context.contentResolver.openInputStream(sourceUri) ?: error("Документ недоступен")
                        var fileSize = 0L
                        source.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (n == 0) continue
                                fileSize += n; total += n
                                require(fileSize <= maxFile && total <= maxTotal) { "Превышен размер архива: 100 МиБ на файл, 512 МиБ всего" }
                                out.writeInt(n); out.write(buffer, 0, n)
                            }
                        }
                        require(fileSize > 0) { "Один из документов пуст" }
                        out.writeInt(0)
                    }
                }
            }
        }

    suspend fun prepare(context: Context, uri: Uri, password: String): Prepared = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "restore-" + UUID.randomUUID())
        require(directory.mkdirs())
        try {
            var result: Prepared? = null
            val source = context.contentResolver.openInputStream(uri) ?: error("Копия недоступна")
            source.use { input ->
                ChunkCipher.decrypt(input, password) { decrypted ->
                    val stream = DataInputStream(decrypted)
                    val payload = BackupCodec.parse(getText(stream))
                    require(payload.formatVersion == 1 && payload.archive == null)
                    val count = stream.readInt()
                    require(count in -1..maxDocuments)
                    var total = 0L
                    val documents = if (count < 0) null else List(count) {
                        val metadata = Gson().fromJson(getText(stream), Metadata::class.java)
                        validate(metadata)
                        val file = File(directory, UUID.randomUUID().toString() + "." + extensions.getValue(metadata.mimeType))
                        var fileSize = 0L
                        file.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = stream.readInt()
                                if (n == 0) break
                                require(n in 1..buffer.size)
                                total += n; fileSize += n
                                require(total <= maxTotal && fileSize <= maxFile)
                                stream.readFully(buffer, 0, n); out.write(buffer, 0, n)
                            }
                        }
                        require(fileSize > 0)
                        Staged(metadata, file)
                    }
                    result = Prepared(payload, documents, directory)
                }
            }
            requireNotNull(result)
        } catch (e: Throwable) { directory.deleteRecursively(); throw e }
    }

    suspend fun restore(context: Context, dao: HealthDao, prepared: Prepared) =
        withContext(Dispatchers.IO + NonCancellable) {
            val staged = prepared.documents
            val created = mutableListOf<File>()
            try {
                if (staged == null) {
                    dao.replaceFullBackup(prepared.payload, null)
                    return@withContext
                }
                val old = dao.exportDocuments()
                val dir = File(context.filesDir, "restored_archive")
                require(dir.isDirectory || dir.mkdirs())
                val rows = staged.map { item ->
                    val file = File(dir, item.file.name)
                    require(!file.exists())
                    created += file
                    item.file.copyTo(file, overwrite = false)
                    val m = item.metadata
                    HealthDocument(title = m.title, mimeType = m.mimeType, note = m.note, addedAt = m.addedAt,
                        uri = FileProvider.getUriForFile(context, context.packageName + ".archive", file).toString())
                }
                dao.replaceFullBackup(prepared.payload, rows)
                old.forEach { ArchiveBackup.deleteOwned(context, it.uri) }
            } catch (e: Exception) { created.forEach { it.delete() }; throw e }
            finally { prepared.discard() }
        }
}
