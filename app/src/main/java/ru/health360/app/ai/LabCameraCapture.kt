package ru.health360.app.ai

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Separate provider: never expose the diary, archive, or other application cache. */
class LabCameraFileProvider : FileProvider()

internal object LabCameraCapture {
    private val namePattern = Regex("capture-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")
    private const val maxBytes = 64L * 1024 * 1024
    private fun directory(context: Context) = File(context.cacheDir, "lab-camera")
    private fun owned(context: Context, token: String): File {
        require(namePattern.matches(token))
        val root = directory(context).canonicalFile
        val file = File(root, token).canonicalFile
        require(file.parentFile == root && file.name == token)
        return file
    }
    private fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".labcamera", file)

    data class Pending(val token: String, val uri: Uri)

    fun create(context: Context): Pending {
        val root = directory(context)
        check(root.isDirectory || root.mkdirs())
        val token = "capture-" + UUID.randomUUID() + ".jpg"
        val file = owned(context, token)
        check(file.createNewFile())
        return try { Pending(token, uri(context, file)) }
        catch (e: Throwable) { file.delete(); throw e }
    }

    fun readUri(context: Context, token: String): Uri {
        val file = owned(context, token)
        val result = uri(context, file)
        context.revokeUriPermission(result,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(file.isFile && file.length() in 1..maxBytes)
        return result
    }

    /** Revoke any grants to the system camera and discard the unreviewed original. */
    fun release(context: Context, token: String) {
        val file = owned(context, token)
        try {
            context.revokeUriPermission(uri(context, file),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } finally {
            check(!file.exists() || file.delete()) { "Unable to remove temporary capture" }
        }
    }

    /** A process killed during capture may leave a file; keep a currently pending capture. */
    fun prune(context: Context, pending: String? = null, now: Long = System.currentTimeMillis()) {
        val cutoff = now - 24 * 60 * 60_000L
        directory(context).listFiles().orEmpty().filter {
            it.isFile && it.name != pending && namePattern.matches(it.name) && it.lastModified() < cutoff
        }.forEach { runCatching { release(context, it.name) } }
    }
}
