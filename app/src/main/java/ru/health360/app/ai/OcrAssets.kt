package ru.health360.app.ai

import android.content.Context
import java.io.File
import java.security.MessageDigest

internal object OcrAssets {
    private val models = mapOf("eng" to (4113088L to "bbef4675053b5b468cdb477053e28b1c698ba08e"),
        "rus" to (3861738L to "b146cb2263acbc6383f8e92ea0ce759537687bb8"))
    private fun valid(file: File, spec: Pair<Long, String>): Boolean {
        if (!file.isFile || file.length() != spec.first) return false
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(("blob " + file.length() + "\u0000").toByteArray(Charsets.UTF_8))
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == spec.second
    }
    @Synchronized fun install(context: Context, directory: File) {
        require(directory.isDirectory || directory.mkdirs())
        models.forEach { (language, spec) ->
            val target = File(directory, "$language.traineddata")
            if (!valid(target, spec)) {
                val temp = File.createTempFile("ocr-", ".tmp", directory)
                try {
                    context.assets.open("tessdata/$language.traineddata").use { input -> temp.outputStream().use { input.copyTo(it) } }
                    check(valid(temp, spec)) { "Языковая модель повреждена" }
                    java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally { temp.delete() }
            }
        }
    }
}
