package fr.delaguila.sunoexporter

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Paroles synchronisées : parsing tolérant de la réponse
 * GET /api/gen/{id}/aligned_lyrics/v3 (forme non figée, multiples alias de
 * champs observés) et lecture/écriture du format LRC.
 */
object LyricsSync {

    data class Cue(val ms: Int, val text: String)

    private val CONTAINERS = listOf(
        "lines", "items", "lyrics_lines", "lyricsLines", "aligned_lyrics",
        "alignedLyrics", "lyric_lines", "lyricLines", "segments", "cues", "data"
    )
    private val TIME_S = listOf("start_s", "startTime", "start_time", "start", "time", "timestamp", "begin", "at", "t")
    private val TIME_MS = listOf("startMs", "start_ms", "startMS", "timeMs", "time_ms", "offsetMs", "offset_ms", "beginMs")
    private val TEXT_KEYS = listOf("text", "line", "lyric", "word", "words", "value", "content", "lyrics")
    private val LRC_STAMP = Regex("\\[(\\d{1,4}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val LRC_OFFSET = Regex("(?im)^\\[offset:([+-]?\\d{1,9})]\\s*$")
    private val LEADING_STAMP = Regex("^\\s*\\[(\\d{1,4}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    private fun findLineArray(payload: Any?, depth: Int = 0): JSONArray? {
        if (depth > 4) return null
        when (payload) {
            is JSONArray -> return payload
            is JSONObject -> for (key in CONTAINERS) {
                val v = payload.opt(key)
                if (v is JSONArray) return v
                if (v is JSONObject) findLineArray(v, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private fun toFinite(v: Any?): Double? = when (v) {
        is Number -> v.toDouble().takeIf { it.isFinite() }
        is String -> v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
        else -> null
    }

    private fun Double.toMsSafe(): Int? =
        if (this > Int.MAX_VALUE - 1.0 || this < 0.0) null
        else Math.round(this).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    /** `[mm:ss.xx]texte` en tête de ligne → (millisecondes, reste). */
    private fun splitLeadingTimestamp(text: String): Pair<Int, String>? {
        val m = LEADING_STAMP.find(text) ?: return null
        val g = m.groupValues
        val frac = (g[3].ifBlank { "0" } + "000").take(3).toInt()
        val ms = (g[1].toInt() * 60 + g[2].toInt()) * 1000 + frac
        return ms to text.substring(m.range.last + 1).trim()
    }

    /** Normalise la réponse aligned_lyrics en repères triés ; vide si aucun temps exploitable. */
    fun parseAligned(payload: JSONObject): List<Cue> {
        val arr = findLineArray(payload) ?: return emptyList()
        val out = ArrayList<Cue>()
        for (i in 0 until arr.length()) {
            val entry = arr.opt(i)
            var text: String? = when (entry) {
                is String -> entry.trim()
                is JSONObject -> TEXT_KEYS.firstNotNullOfOrNull { k ->
                    (entry.opt(k) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                }
                else -> null
            }
            if (text.isNullOrBlank()) continue
            var ms: Int? = null
            splitLeadingTimestamp(text)?.let { (m, rest) -> ms = m; text = rest }
            if (ms == null && entry is JSONObject) {
                ms = TIME_MS.firstNotNullOfOrNull { k -> toFinite(entry.opt(k))?.toLong()?.toInt() }
                    ?: TIME_S.firstNotNullOfOrNull { k -> toFinite(entry.opt(k))?.times(1000)?.toMsSafe() }
                if (ms == null) {
                    val stamps = entry.optJSONArray("timestamps")
                    if (stamps != null && stamps.length() > 0) ms = toFinite(stamps.opt(0))?.times(1000)?.toMsSafe()
                }
            }
            val finalText = text ?: continue
            val finalMs = ms ?: continue
            if (finalText.isBlank() || finalMs < 0) continue
            out.add(Cue(finalMs, finalText))
        }
        return out.withIndex().sortedWith(compareBy({ it.value.ms }, { it.index })).map { it.value }.distinct()
    }

    /** Repères → lignes LRC `[mm:ss.mmm]texte`. */
    fun toLrc(cues: List<Cue>): String = cues.sortedBy { it.ms }.joinToString("\n") {
        String.format(Locale.ROOT, "[%02d:%02d.%03d]%s", it.ms / 60000, it.ms / 1000 % 60, it.ms % 1000, it.text)
    }

    /** Lecture d'un fichier LRC (offset appliqué, horodatages multiples en tête de ligne). */
    fun parseLrc(text: String): List<Cue> {
        val src = text.removePrefix("\uFEFF")
        val shift = LRC_OFFSET.find(src)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<Cue>()
        for (raw in src.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            var consumed = 0
            val stamps = ArrayList<Int>()
            while (true) {
                val m = LRC_STAMP.matchAt(line, consumed) ?: break
                val g = m.groupValues
                val frac = (g[3].ifBlank { "0" } + "000").take(3).toInt()
                stamps.add((g[1].toInt() * 60 + g[2].toInt()) * 1000 + frac)
                consumed = m.range.last + 1
            }
            if (stamps.isEmpty()) continue // en-têtes [ti:], [ar:], [offset:] ignorés
            val body = line.substring(consumed).trim().replace("\u0000", "")
            if (body.isEmpty()) continue
            for (s in stamps) {
                val ms = (s.toLong() + shift).coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                out.add(Cue(ms, body))
            }
        }
        return out.distinct().sortedBy { it.ms }
    }
}
