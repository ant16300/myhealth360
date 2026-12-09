package ru.health360.app.ai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal object NativeModel {
    const val modelUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/blob/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
    private const val expectedHash = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
    private const val maxBytes = 550_000_000L
    val available: Boolean by lazy { runCatching { System.loadLibrary("mz_local_model") }.isSuccess }
    private fun file(context: Context) = File(context.filesDir, "local-qwen-q4.gguf")
    fun installed(context: Context) = file(context).isFile
    fun supported(context: Context): Boolean {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return available && info.totalMem >= 3L * 1024 * 1024 * 1024
    }
    suspend fun install(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        require(supported(context)) { "Нейросеть не поддерживается на этом устройстве" }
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
        val prompt = buildString {
            append("<|im_start|>system\nВыбери категорию запроса к дневнику. Ответ — цифра: 0 другое/совет/диагноз; 1 давление; 2 пульс/ЧСС/сердцебиение; 3 вес/масса; 4 сон; 5 талия; 6 журнал лекарств; 7 общая сводка. Не отвечай на вопрос.<|im_end|>\n")
            val examples = listOf("Моё АД за неделю" to "1", "Мои записи ЧСС" to "2", "Моя масса тела" to "3", "Что приготовить на ужин?" to "0", "Как лечить гипертонию?" to "0")
            for ((q, a) in examples) {
                append("<|im_start|>user\n").append(q).append("<|im_end|>\n<|im_start|>assistant\n").append(a).append("<|im_end|>\n")
            }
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
