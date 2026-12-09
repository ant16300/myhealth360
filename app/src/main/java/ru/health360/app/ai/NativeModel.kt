package ru.health360.app.ai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal object NativeModel {
    const val modelUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"
    private const val expectedHash = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
    private const val maxBytes = 1_250_000_000L
    private const val reserveBytes = 100_000_000L
    const val downloadDescription = "около 1,12 ГБ"
    internal fun enoughStorage(availableBytes: Long): Boolean = availableBytes >= maxBytes + reserveBytes
    val available: Boolean by lazy { runCatching { System.loadLibrary("mz_local_model") }.isSuccess }
    private fun file(context: Context) = File(context.filesDir, "local-qwen-15b-q4.gguf")
    fun installed(context: Context) = file(context).isFile
    fun supported(context: Context): Boolean {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return available && info.totalMem  >= 5L * 1024 * 1024 * 1024
    }
    suspend fun install(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        require(supported(context)) { "Нейросеть не поддерживается на этом устройстве" }
        require(enoughStorage(context.filesDir.usableSpace)) { "Для установки модели нужно не менее 1,35 ГБ свободного места" }
        val tmp = File.createTempFile("qwen-", ".tmp", context.filesDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            val input = context.contentResolver.openInputStream(uri) ?: error("Файл недоступен")
            input.use { source -> tmp.outputStream().use { out ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActiveCompat()
                    val n = source.read(buffer)
                    if (n < 0) break
                    size += n
                    if (size / (8L * 1024 * 1024) != (size - n) / (8L * 1024 * 1024)) {
                        require(context.filesDir.usableSpace >= n.toLong() + reserveBytes) { "Недостаточно свободного места для модели" }
                    }
                    require(size <= maxBytes) { "Размер файла превышен" }
                    digest.update(buffer, 0, n); out.write(buffer, 0, n)
                }
            } }
            require(digest.digest().joinToString("") { "%02x".format(it) } == expectedHash) { "Файл не совпадает с проверенной моделью Qwen" }
            require(tmp.renameTo(file(context))) { "Не удалось сохранить модель" }
        } finally { tmp.delete() }
    }
    private fun kotlin.coroutines.CoroutineContext.ensureActiveCompat() {
        val job = this[kotlinx.coroutines.Job]
        if (job != null && !job.isActive) throw kotlinx.coroutines.CancellationException()
    }
    internal suspend fun smokeTest(context: Context, question: String): DiaryTopic? = route(context, question)
    suspend fun remove(context: Context) = withContext(Dispatchers.IO) { file(context).delete() }
    private external fun generate(path: ByteArray, prompt: ByteArray, diagnostic: Boolean): ByteArray?
    suspend fun route(context: Context, question: String): DiaryTopic? = infer(context, question, false)?.let(::parseLabel)
    internal suspend fun diagnoseSyntheticQuestion(context: Context, question: String): String? = infer(context, question, true)
    private suspend fun infer(context: Context, question: String, diagnostic: Boolean): String? = withContext(Dispatchers.IO) {
        if (!supported(context) || !installed(context)) return@withContext null
        val safe = question.take(400).replace("<", " ").replace(">", " ").replace("\n", " ")
        // Keep category descriptions in the same language as the diary request.
        // Explicit chat turns reduce ambiguity between examples and the new query.
        val prompt = buildString {
            append("<|im_start|>system\nОпредели тему запроса к личному дневнику. Ответь одной цифрой. Не отвечай на сам вопрос.\n")
            append("0 — посторонняя тема, диагноз, лечение или совет; 1 — артериальное давление, АД; 2 — пульс, ЧСС, сердечный ритм; 3 — вес, масса тела; 4 — сон; 5 — обхват талии; 6 — записи о приёме лекарств; 7 — общая сводка дневника. Если запрос не о записях дневника, выбери 0.<|im_end|>\n")
            append("<|im_start|>user\nМои измерения за сегодня<|im_end|>\n<|im_start|>assistant\n7<|im_end|>\n")
            append("<|im_start|>user\nПосоветуй таблетки<|im_end|>\n<|im_start|>assistant\n0<|im_end|>\n")
            append("<|im_start|>user\n").append(safe).append("<|im_end|>\n<|im_start|>assistant\n")
        }
        val output = generate(file(context).absolutePath.toByteArray(Charsets.UTF_8), prompt.toByteArray(Charsets.UTF_8), diagnostic)
            ?.toString(Charsets.UTF_8) ?: return@withContext null
        output
    }
    fun parseLabel(output: String): DiaryTopic? = when (output.trim()) {
        "1" -> DiaryTopic.PRESSURE
        "2" -> DiaryTopic.PULSE
        "3" -> DiaryTopic.WEIGHT
        "4" -> DiaryTopic.SLEEP
        "5" -> DiaryTopic.WAIST
        "6" -> DiaryTopic.MEDICINES
        "7" -> DiaryTopic.ALL
        else -> null
    }
}
