package nl.constantdynamics.powerbooster.tablet

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The tablet link in the home network (docs/TEP.md). No server: the phone finds Tep on the wifi and talks to it
 * directly. Everything that goes over the wire is sealed with AES-256-GCM, with a key derived from the master key
 * M that only travels in the QR code. Tep has the same code in `sync/lan/PbLan.kt`; both are tested against the
 * same test values.
 */
object PbLan {
    const val SERVICE_TYPE = "_tep._tcp."
    const val PORT = 47474
    const val PATH = "/powerbooster/v1/sync"
    private val SALT = "powerbooster/lan/v1".toByteArray()

    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val unb64 = Base64.getUrlDecoder()
    private val random = SecureRandom()

    /** [room] names the link in the clear (so Tep picks the right key); [enc] never leaves the devices. */
    class Keys(val room: String, internal val enc: ByteArray)

    fun newMaster(): String = ByteArray(32).also { random.nextBytes(it) }.let { b64.encodeToString(it) }

    fun validMaster(m: String): Boolean = runCatching { unb64.decode(m).size == 32 }.getOrDefault(false)

    fun keys(master: String): Keys {
        val m = unb64.decode(master)
        require(m.size == 32) { "invalid master" }
        return Keys(b64.encodeToString(hkdf(m, "room".toByteArray(), 9)), hkdf(m, "data".toByteArray(), 32))
    }

    /** What the QR code holds (Tep: tandwiel → Koppelen met QR-code). */
    fun link(master: String) = "tep://koppel?v=1&app=powerbooster&m=$master"

    private fun aad(keys: Keys, dir: String, seq: Long) = "pblan/v1|$dir|${keys.room}|$seq".toByteArray()

    /** `"1." + base64url(iv || ciphertext)`. [dir] is "req" (phone → Tep) or "res" (Tep → phone). */
    fun seal(keys: Keys, dir: String, seq: Long, plain: String, iv: ByteArray = ByteArray(12).also { random.nextBytes(it) }): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keys.enc, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad(keys, dir, seq))
        return "1." + b64.encodeToString(iv + c.doFinal(plain.toByteArray()))
    }

    /** Null when the blob is not for this key, direction and sequence number. */
    fun open(keys: Keys, dir: String, seq: Long, blob: String): String? = try {
        require(blob.startsWith("1."))
        val raw = unb64.decode(blob.substring(2))
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keys.enc, "AES"), GCMParameterSpec(128, raw, 0, 12))
        c.updateAAD(aad(keys, dir, seq))
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (e: Exception) {
        null
    }

    /** HKDF-SHA-256 (RFC 5869) with the salt "powerbooster/lan/v1". */
    private fun hkdf(ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
        val prk = hmac(SALT, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var i = 1
        while (pos < length) {
            t = hmac(prk, t + info + byteArrayOf(i.toByte()))
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            i++
        }
        return out
    }
}
