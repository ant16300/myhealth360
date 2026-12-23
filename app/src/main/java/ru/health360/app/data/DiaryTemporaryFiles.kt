package ru.health360.app.data

import java.io.File

/** Remove only application-owned medical temporary files after an explicit diary erase. */
internal object DiaryTemporaryFiles {
    fun clear(cacheDir: File): Boolean {
        var success = true
        val candidates = listOf(File(cacheDir, "reports"), File(cacheDir, "lab-preview"), File(cacheDir, "lab-camera")) +
            cacheDir.listFiles().orEmpty().filter {
                (it.isDirectory && it.name.matches(Regex("restore-[0-9a-f-]{36}"))) ||
                    (it.isFile && it.name.startsWith("backup-candidate-") && it.name.endsWith(".tmp"))
            }
        for (file in candidates) {
            if (file.exists() && !file.deleteRecursively()) success = false
        }
        return success
    }
}
