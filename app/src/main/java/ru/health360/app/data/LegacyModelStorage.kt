package ru.health360.app.data

import java.io.File

/** Only the old imported model inside the application's own files directory. */
internal object LegacyModelStorage {
    private fun model(filesDir: File) = File(filesDir, "local-qwen-15b-q4.gguf")
    fun size(filesDir: File): Long? = model(filesDir).takeIf { it.isFile }?.length()
    fun remove(filesDir: File): Boolean {
        val file = model(filesDir)
        return !file.exists() || (file.isFile && file.delete() && !file.exists())
    }
}
