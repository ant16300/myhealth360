package ru.health360.app.updates

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val endpoint = "https://api.github.com/repos/ant16300/myhealth360/releases/latest"
    private val stable = Regex("^v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})$")
    private val installed = Regex("^v?(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})(-[a-zA-Z0-9.-]+)?$")
    fun isNewer(tag: String, current: String): Boolean {
        val a = stable.matchEntire(tag) ?: return false
        val b = installed.matchEntire(current) ?: return false
        for (i in 1..3) {
            val comparison = a.groupValues[i].toInt().compareTo(b.groupValues[i].toInt())
            if (comparison != 0) return comparison > 0
        }
        return b.groupValues[4].isNotEmpty()
    }
    fun due(now: Long, last: Long) = last <= 0 || now < last || now - last >= 86_400_000L
    fun releaseUrl(tag: String): String {
        require(stable.matches(tag))
        return "https://github.com/ant16300/myhealth360/releases/tag/$tag"
    }
    suspend fun latest(): String = withContext(Dispatchers.IO) {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "MoeZdorovie-UpdateCheck")
        try {
            check(connection.responseCode == 200)
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                val out = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(out.length + count <= 512 * 1024)
                    out.append(buffer, 0, count)
                }
                out.toString()
            }
            val json = JsonParser.parseString(text).asJsonObject
            require(json.get("draft")?.asBoolean == false && json.get("prerelease")?.asBoolean == false)
            val tag = json.get("tag_name").asString
            require(stable.matches(tag))
            tag
        } finally { connection.disconnect() }
    }
}
