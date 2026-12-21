package fr.delaguila.sunoexporter

import java.util.Locale

data class Cue(val ms: Int, val text: String)
private val stamp = Regex("\\[(\\d{1,5}):([0-5]\\d)(?:[.:](\\d{1,3}))?]")
private val offset = Regex("(?im)^\\[offset:([+-]?\\d{1,9})]\\s*$")

fun parseLrc(text: String): List<Cue> {
    val source = text.removePrefix("\uFEFF")
    val shift = offset.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    return source.lineSequence().flatMap { row ->
        val clean = row.trim()
        var end = 0
        val times = mutableListOf<Int>()
        while (true) {
            val m = stamp.matchAt(clean, end) ?: break
            val ms = (m.groupValues[1].toLong()*60+m.groupValues[2].toInt())*1000 +
                m.groupValues[3].padEnd(3,'0').toInt() + shift
            if (ms <= Int.MAX_VALUE && times.size < 100) times.add(ms.coerceAtLeast(0).toInt())
            end = m.range.last+1
        }
        val line = clean.substring(end).trim().replace("\u0000", "")
        times.asSequence().filter { line.isNotBlank() }.map { Cue(it,line) }
    }.take(10000).distinct().sortedBy { it.ms }.toList()
}

data class LyricsDocument(val fields: Map<String,String> = emptyMap(), val lyrics: String = "", val cues: List<Cue> = emptyList()) {
    fun lrc() = cues.sortedBy { it.ms }.joinToString("\n", postfix = if (cues.isEmpty()) "" else "\n") {
        String.format(Locale.ROOT,"[%02d:%02d.%03d]%s",it.ms/60000,it.ms/1000%60,it.ms%1000,it.text)
    }
    fun asTxt() = buildString {
        fields.forEach { (k,v) -> appendLine("$k: $v") }
        if (cues.isNotEmpty()) { appendLine("lyrics_sync:"); append(lrc()) }
        appendLine("lyrics:")
        appendLine(lyrics)
    }
    companion object {
        private val header = Regex("^([A-Za-z][A-Za-z0-9_]*):\\s*(.*)$")
        fun parse(source: String): LyricsDocument {
            val fields = linkedMapOf<String,String>()
            val sync = mutableListOf<String>()
            val plain = mutableListOf<String>()
            var section = 0
            for (line in source.removePrefix("\uFEFF").lineSequence()) {
                if (section == 2) { plain.add(line); continue }
                val match = header.matchEntire(line)
                when (match?.groupValues?.get(1)?.lowercase(Locale.ROOT)) {
                    "lyrics_sync" -> { section = 1; sync.add(match.groupValues[2]) }
                    "lyrics" -> { section = 2; plain.add(match.groupValues[2]) }
                    null -> if (section == 1) sync.add(line)
                    else -> fields[match.groupValues[1].lowercase(Locale.ROOT)] = match.groupValues[2].trim()
                }
            }
            val full = plain.joinToString("\n").trim()
            val inline = parseLrc(full)
            val cues = parseLrc(sync.joinToString("\n")).ifEmpty { inline }
            val lyrics = if (inline.isEmpty() || parseLrc(sync.joinToString("\n")).isNotEmpty()) full
                else full.lineSequence().map { row ->
                    var end = 0
                    while (true) { val m = stamp.matchAt(row, end) ?: break; end = m.range.last+1 }
                    row.substring(end)
                }.joinToString("\n").trim()
            return LyricsDocument(fields,lyrics,cues)
        }
    }
}
