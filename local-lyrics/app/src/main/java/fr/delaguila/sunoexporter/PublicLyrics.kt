package fr.delaguila.sunoexporter

import org.json.JSONArray

object PublicLyrics {
    private val id = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    fun songId(value:String):String? {
        val v = value.trim()
        if (id.matches(v)) return v.lowercase()
        val uri = runCatching { java.net.URI(v) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host !in setOf("suno.com","www.suno.com") || uri.userInfo != null || uri.port != -1) return null
        return uri.path?.removePrefix("/song/")?.takeIf { uri.path.startsWith("/song/") && id.matches(it) }?.lowercase()
    }
    private val heading = Regex("<h3\\b[^>]*>\\s*Lyrics\\s*</h3>\\s*</div>\\s*<p\\b[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL,RegexOption.IGNORE_CASE))
    private val textStart = Regex("(?:^|\\n)[0-9a-f]+:T([0-9a-f]+),")
    private val payloads = Regex("<script[^>]*>\\s*self\\.__next_f\\.push\\((.*?)\\)\\s*</script>",RegexOption.DOT_MATCHES_ALL)
    private fun flat(value:String) = value.trim().replace(Regex("\\s+")," ")

    /** Read only text surfaced by the public Lyrics section. Never loads audio or follows redirects. */
    fun extract(html:String, htmlText:(String)->String):String? {
        val p = heading.find(html)?.groupValues?.get(1) ?: return null
        val visible = htmlText(p.substringBefore("<!--").substringBefore("<template").substringBefore("<button")).trim()
        if (visible.isBlank()) return null
        val needsExpansion = "<template" in p || "<button" in p
        if (!needsExpansion) return visible
        val rows = payloads.findAll(html).take(1000).mapNotNull { m -> runCatching {
            JSONArray(m.groupValues[1]).let { if (it.optInt(0)==1) it.optString(1) else null }
        }.getOrNull() }.joinToString("")
        val bytes = rows.toByteArray(Charsets.UTF_8)
        val prefix = flat(visible)
        return textStart.findAll(rows).take(200).mapNotNull { m ->
            val size = m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..96000 } ?: return@mapNotNull null
            val start = rows.substring(0,m.range.last+1).toByteArray(Charsets.UTF_8).size
            if (start+size > bytes.size) null else String(bytes,start,size,Charsets.UTF_8).trim()
        }.filter { flat(it).startsWith(prefix) }.distinct().singleOrNull()
    }
}
