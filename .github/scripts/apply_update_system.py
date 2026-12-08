from pathlib import Path

root = Path(__file__).resolve().parents[2] / "Health360"
app = root / "app"
main_path = app / "src/main/java/ru/health360/app/MainActivity.kt"
main = main_path.read_text(encoding="utf-8")

update_file = app / "src/main/java/ru/health360/app/update/AppUpdateManager.kt"
update_file.parent.mkdir(parents=True, exist_ok=True)
update_file.write_text(r"""package ru.health360.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.health360.app.MainActivity
import ru.health360.app.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppRelease(
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String
)

object AppUpdateManager {
    private const val RELEASE_API = "https://api.github.com/repos/ant16300/myhealth360/releases/latest"
    private const val CHANNEL_ID = "app_updates"

    suspend fun check(context: Context): AppRelease? = withContext(Dispatchers.IO) {
        val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "MoeZdorovie-Android")
        }
        try {
            if (connection.responseCode == 404) return@withContext null
            check(connection.responseCode == 200) { "Сервер обновлений недоступен (${connection.responseCode})" }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val version = json.optString("tag_name").removePrefix("v").trim()
            if (version.isBlank() || compareVersions(version, currentVersion(context)) <= 0) return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            var apk: JSONObject? = null
            for (i in 0 until assets.length()) {
                val candidate = assets.optJSONObject(i) ?: continue
                if (candidate.optString("name").endsWith(".apk", ignoreCase = true)) {
                    apk = candidate
                    break
                }
            }
            val asset = apk ?: return@withContext null
            val digest = asset.optString("digest").removePrefix("sha256:").lowercase()
            check(digest.matches(Regex("[0-9a-f]{64}"))) { "У обновления отсутствует корректная SHA-256 контрольная сумма" }
            AppRelease(version, asset.getString("browser_download_url"), digest, json.optString("body"))
        } finally {
            connection.disconnect()
        }
    }

    fun currentVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"

    private fun compareVersions(left: String, right: String): Int {
        val a = left.split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
        val b = right.split(".", "-", "+").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    suspend fun downloadAndInstall(context: Context, release: AppRelease) = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File(folder, "update-${release.versionName}.apk")
        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MoeZdorovie-Android")
        }
        try {
            check(connection.responseCode == 200) { "Не удалось скачать APK (${connection.responseCode})" }
            connection.inputStream.use { input -> apk.outputStream().use { output -> input.copyTo(output) } }
        } finally {
            connection.disconnect()
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
        check(actual == release.sha256) { apk.delete(); "Контрольная сумма APK не совпала. Установка отменена" }
        withContext(Dispatchers.Main) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                val settings = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settings)
                throw IllegalStateException("Разрешите установку обновлений для приложения и повторите попытку")
            }
            val contentUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
            val install = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(install)
        }
    }

    fun schedule(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<AppUpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "health_app_update_check", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    internal fun notifyUpdate(context: Context, release: AppRelease) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Обновления приложения", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 1701, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Доступно обновление ${release.versionName}")
            .setContentText("Откройте «Моё здоровье», чтобы установить новую версию")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(1701, notification)
    }
}

class AppUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        AppUpdateManager.check(applicationContext)?.let { AppUpdateManager.notifyUpdate(applicationContext, it) }
        Result.success()
    } catch (_: Exception) {
        Result.retry()
    }
}
""", encoding="utf-8")

manifest_path = app / "src/main/AndroidManifest.xml"
manifest = manifest_path.read_text(encoding="utf-8")
if 'android.permission.REQUEST_INSTALL_PACKAGES' not in manifest:
    manifest = manifest.replace('<uses-permission android:name="android.permission.INTERNET" />',
        '<uses-permission android:name="android.permission.INTERNET" />\n    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />')
if 'androidx.core.content.FileProvider' not in manifest:
    manifest = manifest.replace('</application>', '''        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/file_paths" />
        </provider>
    </application>''')
manifest_path.write_text(manifest, encoding="utf-8")
paths = app / "src/main/res/xml"
paths.mkdir(parents=True, exist_ok=True)
(paths / "file_paths.xml").write_text('''<?xml version="1.0" encoding="utf-8"?>
<paths xmlns:android="http://schemas.android.com/apk/res/android">
    <cache-path name="update_apks" path="updates/" />
</paths>
''', encoding="utf-8")

if "import ru.health360.app.update.AppUpdateManager" not in main:
    main = main.replace("import ru.health360.app.reminders.ReminderScheduler", "import ru.health360.app.reminders.ReminderScheduler\nimport ru.health360.app.update.AppUpdateManager\nimport ru.health360.app.update.AppRelease")
main = main.replace("        val dao = HealthDatabase.get(this).dao()", "        AppUpdateManager.schedule(this)\n        val dao = HealthDatabase.get(this).dao()", 1)
main = main.replace(
    "    LaunchedEffect(reminders) { ReminderScheduler.scheduleAll(context, reminders) }",
    """    LaunchedEffect(reminders) { ReminderScheduler.scheduleAll(context, reminders) }
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) { AppUpdateManager.check(context) }
                ?.let { AppUpdateManager.notifyUpdate(context, it) }
        }
    }""",
    1
)
main_path.write_text(main, encoding="utf-8")

gradle_path = app / "build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
gradle = gradle.replace('versionCode = 9', 'versionCode = 10').replace('versionName = "1.6.1"', 'versionName = "1.6.2"')
gradle_path.write_text(gradle, encoding="utf-8")

readme_path = root / "README.md"
readme = readme_path.read_text(encoding="utf-8")
readme = readme.replace("- Нет разрешения INTERNET; медицинские записи хранятся в локальной базе приложения. Health Connect — системный компонент Android, доступ к которому управляется пользователем.",
    "- Медицинские записи хранятся локально; интернет используется для загрузки языковых файлов OCR и проверки обновлений через GitHub. Дневник здоровья не отправляется в сервис обновлений.")
if "## Обновление 1.6.2" not in readme:
    readme += "\\n\\n## Обновление 1.6.2\\n- Автоматическая проверка обновлений при запуске и в фоне примерно раз в сутки.\\n- Загрузка APK с проверкой SHA-256 перед установкой.\\n- Установка поверх текущей версии без удаления приложения; локальная база Room не очищается при обычном обновлении с той же подписью.\\n"
readme_path.write_text(readme, encoding="utf-8")

print("Updater worker, APK integrity verification, FileProvider and version 1.6.2 applied")
