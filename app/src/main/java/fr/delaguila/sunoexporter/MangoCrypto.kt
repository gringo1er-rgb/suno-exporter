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
 *
 * Suno a fait évoluer le format du payload par vagues ; ce portage accepte
 * toutes les variantes connues (glt/fields au niveau racine ou sous "data",
 * enveloppes encodées en base64 ou hex, AAD = identifiant de clip ou champ
 * "aad", clés de 16 à 32 octets, média mp4 ou webm) et n'échoue qu'après
 * avoir tout essayé, avec un message lisible plutôt que la chaîne brute de
 * Conscrypt (BAD_DECRYPT).
 */
object MangoCrypto {

    private fun sha256(s: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

    /** Variantes de décodage d'une enveloppe : base64 (référence) puis hex. */
    private fun decodeVariants(s: String): List<ByteArray> {
        val clean = s.trim()
        val out = ArrayList<ByteArray>(2)
        try { out.add(android.util.Base64.decode(clean, android.util.Base64.DEFAULT)) } catch (_: Exception) {}
        if (clean.matches(Regex("^[0-9a-fA-F]+$")) && clean.length % 2 == 0) {
            try {
                out.add(ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() })
            } catch (_: Exception) {}
        }
        return out
    }

    private fun unpackEnvelope(raw: ByteArray, userKey: SecretKeySpec, aad: ByteArray): ByteArray {
        // Enveloppe GCM : nonce(12) || ciphertext || tag(16). Les tailles 16/32
        // sans enveloppe désignent une clé déjà en clair (ancienne variante).
        if (raw.size == 16 || raw.size == 32) return raw
        require(raw.size >= 28) { "enveloppe trop courte (${raw.size})" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, userKey, GCMParameterSpec(128, raw, 0, 12))
        cipher.updateAAD(aad)
        return cipher.doFinal(raw, 12, raw.size - 12)
    }

    /** AES-CTR avec compteur 128 bits complet (WebCrypto length=128). */
    private fun ctrXor(data: ByteArray, key: ByteArray, counter: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
        return cipher.doFinal(data)
    }

    /** AES-CTR où seuls les 64 bits de poids faible incrémentent (WebCrypto length=64). */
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
            for (b in 15 downTo 8) {
                val v = (block[b].toInt() and 0xFF) + 1
                block[b] = (v and 0xFF).toByte()
                if (v <= 0xFF) break
            }
            i += n
        }
        return out
    }

    private fun looksLikeMedia(data: ByteArray): Boolean {
        val head = data.copyOfRange(0, minOf(64, data.size))
        val text = String(head, Charsets.ISO_8859_1)
        val webm = head.size >= 4 && head[0] == 0x1a.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xdf.toByte() && head[3] == 0xa3.toByte()
        return text.contains("ftyp") || webm
    }

    private fun fieldNames(o: JSONObject): String =
        o.keys().asSequence().sorted().joinToString(",")

    /**
     * Déchiffre le média chiffré d'un clip.
     * @param jwt token d'accès Clerk courant — depuis fin 2026 le payload
     *        rights ne contient plus de `glt` : la KEK est SHA-256 du JWT.
     * @return octets du conteneur ISO-BMFF (Opus ou AAC dedans) ou WebM.
     */
    fun decryptMedia(rights: JSONObject, clipId: String, media: ByteArray, jwt: String? = null): ByteArray {
        // Flux direct non chiffré (Suno en sert parfois).
        if (looksLikeMedia(media)) return media
        val data = rights.optJSONObject("data")
        val glt = rights.optString("glt", "").ifBlank { data?.optString("glt", "") ?: "" }
        val keyStr = rights.optString("key", "").ifBlank { data?.optString("key", "") ?: "" }
        val ivStr = rights.optString("iv", "").ifBlank { data?.optString("iv", "") ?: "" }
        if (keyStr.isBlank() || ivStr.isBlank())
            throw SunoException("Payload rights sans key/iv (clip $clipId) — champs : ${fieldNames(rights)}")
        // KEK : SHA-256 du JWT d'accès (flux connecté actuel), puis celle du
        // glt (ancienne variante / flux anonyme).
        val userKeys = ArrayList<SecretKeySpec>(2)
        if (!jwt.isNullOrBlank()) userKeys.add(SecretKeySpec(sha256(jwt), "AES"))
        if (glt.isNotBlank()) userKeys.add(SecretKeySpec(sha256(glt), "AES"))
        if (userKeys.isEmpty())
            throw SunoException("Payload rights sans glt et token absent (clip $clipId) — champs : ${fieldNames(rights)}")

        // AAD : l'implémentation de référence utilise l'identifiant de clip ;
        // certaines réponses portent un champ "aad" distinct. Les deux, clipId d'abord.
        val aads = ArrayList<ByteArray>(2)
        aads.add(clipId.toByteArray())
        val aadField = rights.optString("aad", "").ifBlank { data?.optString("aad", "") ?: "" }
        if (aadField.isNotBlank() && aadField != clipId) aads.add(aadField.toByteArray())

        val keyVariants = decodeVariants(keyStr)
        val ivVariants = decodeVariants(ivStr)

        for (userKey in userKeys) {
            for (aad in aads) {
                for (keyRaw in keyVariants) {
                    for (ivRaw in ivVariants) {
                        val contentKey = try { unpackEnvelope(keyRaw, userKey, aad) } catch (_: Exception) { continue }
                        val contentIv = try { unpackEnvelope(ivRaw, userKey, aad) } catch (_: Exception) { continue }
                        val ck = if (contentKey.size > 32) contentKey.copyOfRange(0, 32) else contentKey
                        if (ck.size != 16 && ck.size != 24 && ck.size != 32) continue
                        val counter = ByteArray(16).also { contentIv.copyInto(it, 0, 0, minOf(16, contentIv.size)) }
                        for (plain in listOfNotNull(
                            runCatching { ctrXor(media, ck, counter) }.getOrNull(),
                            runCatching { ctrXor64(media, ck, counter) }.getOrNull()
                        )) {
                            if (looksLikeMedia(plain)) return plain
                        }
                    }
                }
            }
        }
        throw SunoException(
            "Déchiffrement impossible après toutes variantes (clip $clipId) — " +
                "champs rights : ${fieldNames(rights)} ; KEK essayées : " +
                "${if (jwt != null) "jwt" else ""}${if (glt.isNotBlank()) (if (jwt != null) "+glt" else "glt") else ""} ; " +
                "média ${media.size} octets. Les droits expirent vite : relancez l'export."
        )
    }

    fun mediaUrlFor(rights: JSONObject, clipId: String): String {
        val data = rights.optJSONObject("data")
        rights.optString("media_url").takeIf { it.startsWith("http") }?.let { return it }
        data?.optString("media_url")?.takeIf { it.startsWith("http") }?.let { return it }
        val urls = rights.optJSONArray("media_urls") ?: data?.optJSONArray("media_urls")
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
