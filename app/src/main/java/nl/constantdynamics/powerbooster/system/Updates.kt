package nl.constantdynamics.powerbooster.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/**
 * Looks on GitHub for a newer release, the same way Tep does: the newest release's version and the address of its
 * APK. Nothing is sent but the request itself; no identifiers, no data from the app.
 */
object Updates {
    private const val LATEST = "https://api.github.com/repos/constantdynamics/powerbooster/releases/latest"

    data class Release(val version: String, val apkUrl: String)

    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PowerBooster-Android")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val json = Json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonObject
                val tag = json["tag_name"]?.jsonPrimitive?.content?.removePrefix("v") ?: return@runCatching null
                val apk = json["assets"]?.jsonArray?.map { it.jsonObject }
                    ?.firstOrNull { (it["name"]?.jsonPrimitive?.content ?: "").endsWith(".apk") }
                    ?.let { (it as JsonObject)["browser_download_url"]?.jsonPrimitive?.content }
                    ?: json["html_url"]?.jsonPrimitive?.content ?: return@runCatching null
                Release(tag, apk)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    /** 1.2.10 > 1.2.9; anything after a dash (e.g. -debug) is ignored. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
