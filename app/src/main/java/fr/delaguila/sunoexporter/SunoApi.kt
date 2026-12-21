package fr.delaguila.sunoexporter

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Workspace(val id: String, val name: String, val clipCount: Int)

data class Clip(
    val id: String,
    val title: String,
    val artist: String,
    val tags: String,
    val model: String,
    val duration: Double,
    val createdAt: String,
    val prompt: String,
    val lyrics: String,
    val imageUrl: String,
    val audioUrl: String,
    val workspaceId: String,
    val raw: JSONObject
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("display_name", artist)
        .put("tags", tags).put("major_model_version", model)
        .put("duration", duration).put("created_at", createdAt)
        .put("prompt", prompt).put("lyrics", lyrics)
        .put("image_large_url", imageUrl).put("audio_url", audioUrl)
        .put("project", JSONObject().put("id", workspaceId))
}

/** Durée en secondes cherchée dans toutes les formes connues du payload
 *  (le feed v3 ne la fournit plus toujours au même endroit). */
internal fun extractDuration(raw: JSONObject): Double {
    fun parse(v: Any?): Double? = when (v) {
        is Number -> v.toDouble().takeIf { it > 0 }
        is String -> v.trim().let { s ->
            if (s.contains(":")) {
                val p = s.split(":").mapNotNull { it.toIntOrNull() }
                when (p.size) {
                    2 -> (p[0] * 60 + p[1]).toDouble()
                    3 -> (p[0] * 3600 + p[1] * 60 + p[2]).toDouble()
                    else -> null
                }.takeIf { it != null && it > 0 }
            } else s.toDoubleOrNull()?.takeIf { it > 0 }
        }
        else -> null
    }
    for (k in listOf("duration", "duration_s", "audio_duration")) parse(raw.opt(k))?.let { return it }
    for (k in listOf("entity", "metadata", "clip", "data")) {
        val inner = raw.optJSONObject(k) ?: continue
        for (kk in listOf("duration", "duration_s", "audio_duration")) parse(inner.opt(kk))?.let { return it }
    }
    (raw.optJSONArray("media_urls") ?: raw.optJSONObject("data")?.optJSONArray("media_urls"))?.let { arr ->
        for (i in 0 until arr.length()) {
            parse(arr.optJSONObject(i)?.opt("duration"))?.let { return it }
        }
    }
    return 0.0
}

/** Paroles : le champ peut arriver en chaîne, objet {lyrics}, tableau de
 *  lignes/objets, ou niché dans metadata (selon modèle et endpoint). */
internal fun extractLyrics(raw: JSONObject): String {
    fun from(v: Any?): String = when (v) {
        is String -> v
        is JSONObject -> v.optString("lyrics", "").ifBlank { v.optString("text", "") }
        is JSONArray -> (0 until v.length()).joinToString("\n") { i ->
            when (val e = v.opt(i)) {
                is String -> e
                is JSONObject -> e.optString("line", "").ifBlank { e.optString("text", "") }
                else -> ""
            }
        }
        else -> ""
    }
    return from(raw.opt("lyrics"))
        .ifBlank { from(raw.optJSONObject("metadata")?.opt("lyrics")) }
        .ifBlank { from(raw.optJSONObject("data")?.opt("lyrics")) }
}

class SunoException(message: String, val status: Int = 0) : Exception(message)

/**
 * Client for the Suno studio API (studio-api-prod.suno.com), mirroring the
 * headers the web app sends: Clerk JWT + device-id + browser-token.
 */
class SunoApi(private val ctx: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    companion object {
        const val API_BASE = "https://studio-api-prod.suno.com"
        const val MANGO_CDN = "https://d2lwuy8qc234o3.cloudfront.net"
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val JSON_MT = "application/json".toMediaType()
    }

    private fun browserToken(): String =
        JSONObject().put(
            "token",
            android.util.Base64.encodeToString(
                JSONObject().put("timestamp", System.currentTimeMillis()).toString().toByteArray(),
                android.util.Base64.NO_WRAP
            )
        ).toString()

    private suspend fun request(path: String, body: String? = null, method: String? = null): JSONObject {
        val token = ClerkAuth.accessToken(ctx)
            ?: throw SunoException("Non connecté à Suno", 401)
        val url = if (path.startsWith("http")) path else API_BASE + path
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .header("Content-Type", "application/json")
            .header("Origin", "https://suno.com")
            .header("Referer", "https://suno.com/")
            .header("device-id", ctx.deviceId())
            .header("browser-token", browserToken())
            .header("Authorization", ("Be" + "arer ") + token)
        when {
            body != null -> req.method(method ?: "POST", body.toRequestBody(JSON_MT))
            method != null -> req.method(method, null)
            else -> req.get()
        }
        return withContext(Dispatchers.IO) {
            http.newCall(req.build()).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    throw SunoException("HTTP ${resp.code} sur $path", resp.code)
                }
                try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            }
        }
    }

    /** GET /api/project/me — user workspaces. */
    suspend fun workspaces(): List<Workspace> {
        val out = ArrayList<Workspace>()
        var page = 1
        while (page <= 20) {
            val data = request("/api/project/me?page=$page&sort=created_at&show_trashed=false&exclude_shared=false")
            val arr: JSONArray = data.optJSONArray("projects")
                ?: data.optJSONObject("data")?.optJSONArray("projects")
                ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id").ifBlank { o.optString("project_id") }
                if (id.isBlank()) continue
                out.add(
                    Workspace(
                        id = id,
                        name = o.optString("name").ifBlank { o.optString("title").ifBlank { id } },
                        clipCount = o.optInt("clip_count", -1)
                    )
                )
            }
            val total = data.optInt("num_total_results", out.size)
            if (arr.length() == 0 || out.size >= total) break
            page++
        }
        return out
    }

    /** POST /api/feed/v3 — one cursor page of clips inside a workspace. */
    suspend fun feedPage(workspaceId: String, cursor: String?): Pair<List<Clip>, String?> {
        val filters = JSONObject().put(
            "workspace",
            JSONObject().put("presence", "True").put("workspaceId", workspaceId)
        )
        val body = JSONObject()
            .put("cursor", cursor ?: JSONObject.NULL)
            .put("limit", 100)
            .put("filters", filters)
        val data = request("/api/feed/v3", body.toString())
        val root = data.optJSONObject("data") ?: data
        val entries = root.optJSONArray("entries") ?: root.optJSONArray("clips") ?: JSONArray()
        val clips = ArrayList<Clip>()
        if (root.optJSONArray("clips") != null) {
            collectClips(root.optJSONArray("clips")!!, clips)
        } else {
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                val inner = e.optJSONArray("clips")
                if (inner != null) collectClips(inner, clips) else normalize(e)?.let { clips.add(it) }
            }
        }
        val next = root.optString("next_cursor", "").ifBlank { null }
        val hasMore = root.opt("has_more")
        val done = hasMore != null && hasMore != true && hasMore != "True"
        return clips to if (done) null else next
    }

    private fun collectClips(arr: JSONArray, out: ArrayList<Clip>) {
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { normalize(it) }?.let { out.add(it) }
        }
    }

    private fun normalize(raw: JSONObject): Clip? {
        val id = raw.optString("id").ifBlank { return null }
        val tagsArr = raw.optJSONArray("tags")
        val tags = when {
            tagsArr != null -> (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it, null) }.joinToString(", ")
            else -> raw.optString("tags", "")
        }
        val lyricsObj = raw.optJSONObject("lyrics")
        val lyrics = extractLyrics(raw).ifBlank { lyricsObj?.optString("lyrics", "") ?: "" }
        val project = raw.optJSONObject("project")
        return Clip(
            id = id,
            title = raw.optString("title").ifBlank { "Suno Track" },
            artist = raw.optString("display_name").ifBlank { raw.optString("author").ifBlank { "Suno AI" } },
            tags = tags,
            model = raw.optString("major_model_version").ifBlank { raw.optString("model_version", "") },
            duration = extractDuration(raw),
            createdAt = raw.optString("created_at", ""),
            prompt = raw.optString("prompt").ifBlank { raw.optString("gpt_description_prompt", "") },
            lyrics = lyrics,
            imageUrl = raw.optString("image_large_url").ifBlank { raw.optString("image_url", "") },
            audioUrl = raw.optString("audio_url", ""),
            workspaceId = project?.optString("id").orEmpty().ifBlank { raw.optString("project_id", "") },
            raw = raw
        )
    }

    /** GET /api/clip/{id} — fresh metadata for one clip. */
    suspend fun clip(id: String): Clip? {
        val data = request("/api/clip/$id")
        val root = data.optJSONObject("data") ?: data
        val raw = root.optJSONObject("clip") ?: root
        return normalize(raw)
    }

    /** GET /api/gen/{id}/aligned_lyrics/v3 — paroles synchronisées (forme tolérante). */
    suspend fun alignedLyrics(clipId: String): JSONObject =
        request("/api/gen/$clipId/aligned_lyrics/v3")

    /** Repli : paroles de la page publique suno.com/song/{id} (jamais d'horodatage). */
    suspend fun publicLyrics(clipId: String): String? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://suno.com/song/$clipId")
            .header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .get().build()
        http.newCall(req).execute().use { resp ->
            android.util.Log.i("SunoExporter", "publicLyrics($clipId): HTTP ${resp.code}, ${resp.body?.contentLength()} octets")
            if (!resp.isSuccessful) return@use null
            val len = resp.body?.contentLength() ?: -1L
            if (len > 2L * 1024 * 1024) return@use null
            val html = resp.body?.string() ?: return@use null
            if (html.length > 2 * 1024 * 1024) return@use null
            val out = PublicLyrics.extract(html) { htmlFragment ->
                android.text.Html.fromHtml(htmlFragment.replace("\n", "<br>"), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            }
            if (out == null) android.util.Log.i("SunoExporter", "publicLyrics: extraction nulle sur ${html.length} octets (heading=${PublicLyrics.hasLyricsHeading(html)})")
            out
        }
    }

    /** POST /api/mango/rights — DRM rights payload for the m4a source. */
    suspend fun mangoRights(clipId: String): JSONObject {
        val body = JSONObject().put(
            "content_params",
            JSONObject().put("content_id", clipId).put("content_type", "clip")
        ).toString()
        val data = request("/api/mango/rights", body)
        return data.optJSONObject("data") ?: data
    }

    /** JWT d'accès courant — sert de KEK (SHA-256) au déchiffrement Mango. */
    suspend fun currentToken(): String? = ClerkAuth.accessToken(ctx)

    /** Raw GET returning bytes (media CDN, cover art). */
    suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA)
            .header("Referer", "https://suno.com/").get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw SunoException("HTTP ${resp.code} sur le média", resp.code)
            resp.body?.bytes() ?: throw SunoException("Réponse vide pour $url")
        }
    }
}
