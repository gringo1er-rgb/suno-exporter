package fr.delaguila.sunoexporter

import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * "Mango DRM" M4A decryption — same pipeline as the Suno Tracks Exporter
 * browser extension: the rights payload carries an AES-GCM-wrapped content
 * key/iv (user key = SHA-256 of glt), the media itself is AES-CTR.
 */
object MangoCrypto {

    private val counterSeq = AtomicLong(0)

    private fun decodeKeyMaterial(s: String): ByteArray {
        val clean = s.trim()
        if (clean.matches(Regex("^[0-9a-fA-F]+$")) && clean.length % 2 == 0 && !clean.contains('=')) {
            return ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
        return android.util.Base64.decode(clean, android.util.Base64.DEFAULT)
    }

    private fun unpackEnvelope(raw: ByteArray, userKey: SecretKeySpec, aad: ByteArray): ByteArray {
        if (raw.size == 16 || raw.size == 32) return raw
        if (raw.size >= 28) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, userKey, GCMParameterSpec(128, raw, 0, 12))
            cipher.updateAAD(aad)
            return cipher.doFinal(raw, 12, raw.size - 12)
        }
        return raw
    }

    /** AES-CTR with a full 128-bit counter block (WebCrypto length=128). */
    private fun ctrXor(data: ByteArray, key: ByteArray, counter: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
        return cipher.doFinal(data)
    }

    /** AES-CTR where only the low 64 bits increment (WebCrypto length=64). */
    private fun ctrXor64(data: ByteArray, key: ByteArray, counter: ByteArray): ByteArray {
        val ecb = Cipher.getInstance("AES/ECB/NoPadding")
        ecb.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val out = ByteArray(data.size)
        val block = counter.copyOf(16)
        val keystream = ByteArray(16)
        var i = 0
        while (i < data.size) {
            val n = minOf(16, data.size - i)
            ecb.update(block, 0, 16, keystream)
            for (j in 0 until n) out[i + j] = (data[i + j].toInt() xor keystream[j].toInt()).toByte()
            // increment last 8 bytes big-endian
            for (b in 15 downTo 8) {
                val v = (block[b].toInt() and 0xFF) + 1
                block[b] = (v and 0xFF).toByte()
                if (v <= 0xFF) break
            }
            i += n
        }
        return out
    }

    /**
     * Decrypts the encrypted m4a for a clip.
     * @return plaintext MP4 bytes (Opus or AAC inside).
     */
    fun decryptMedia(rights: JSONObject, clipId: String, media: ByteArray): ByteArray {
        val glt = rights.optString("glt", "")
        val keyStr = rights.optString("key", "").ifBlank { rights.optJSONObject("data")?.optString("key", "") ?: "" }
        val ivStr = rights.optString("iv", "").ifBlank { rights.optJSONObject("data")?.optString("iv", "") ?: "" }
        if (keyStr.isBlank() || ivStr.isBlank()) {
            throw SunoException("Payload rights sans key/iv (clip $clipId)")
        }
        val userKey = SecretKeySpec(
            MessageDigest.getInstance("SHA-256").digest(glt.toByteArray()), "AES"
        )
        val aad = (rights.optString("aad", "").ifBlank { clipId }).toByteArray()

        val contentKey = unpackEnvelope(decodeKeyMaterial(keyStr), userKey, aad).copyOfRange(0, 32)
        val contentIv = unpackEnvelope(decodeKeyMaterial(ivStr), userKey, aad)
        val counter = ByteArray(16).also { contentIv.copyInto(it, 0, 0, minOf(16, contentIv.size)) }

        val plain = try {
            ctrXor(media, contentKey, counter)
        } catch (_: Exception) {
            ctrXor64(media, contentKey, counter)
        }
        // Sanity: a decrypted Suno m4a is an ISO-BMFF container ("ftyp" near the start).
        val head = String(plain, 0, minOf(64, plain.size), Charsets.ISO_8859_1)
        if (!head.contains("ftyp")) {
            // try the 64-bit counter variant if we used 128
            val alt = try { ctrXor64(media, contentKey, counter) } catch (_: Exception) { plain }
            val altHead = String(alt, 0, minOf(64, alt.size), Charsets.ISO_8859_1)
            if (!altHead.contains("ftyp")) {
                throw SunoException("Déchiffrement incohérent (clip $clipId)")
            }
            return alt
        }
        return plain
    }

    fun mediaUrlFor(rights: JSONObject, clipId: String): String {
        rights.optString("media_url").takeIf { it.startsWith("http") }?.let { return it }
        rights.optJSONObject("data")?.optString("media_url")?.takeIf { it.startsWith("http") }?.let { return it }
        val urls = rights.optJSONArray("media_urls")
        if (urls != null) {
            for (i in 0 until urls.length()) {
                val o = urls.optJSONObject(i) ?: continue
                val ct = o.optString("content_type", "")
                val u = o.optString("url", "")
                if (u.startsWith("http") && ct.contains("m4a")) return u
            }
        }
        return "${MANGO_CDN_FALLBACK}/1/clip/$clipId.m4a"
    }

    private const val MANGO_CDN_FALLBACK = "https://d2lwuy8qc234o3.cloudfront.net"
}
