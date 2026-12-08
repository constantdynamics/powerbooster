package nl.constantdynamics.powerbooster.tablet

import java.net.HttpURLConnection
import java.net.URL

/** One request to Tep over plain HTTP inside the home network; the body itself is sealed (see [PbLan]). */
object TabletClient {
    class Answer(val code: Int, val body: String)

    /** "192.168.1.20" → "192.168.1.20:47474"; keeps an explicit port. Null for something that is not an address. */
    fun normalize(address: String?): String? {
        val a = address?.trim()?.removePrefix("http://")?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
        if (!Regex("^[A-Za-z0-9.\\-]+(:\\d{1,5})?$").matches(a)) return null
        return if (a.contains(':')) a else "$a:${PbLan.PORT}"
    }

    fun post(address: String, body: String, connectMs: Int = 2_500, readMs: Int = 6_000): Answer {
        val c = URL("http://$address${PbLan.PATH}").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.doOutput = true
            c.useCaches = false
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = body.toByteArray()
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return Answer(code, text)
        } finally {
            c.disconnect()
        }
    }
}
