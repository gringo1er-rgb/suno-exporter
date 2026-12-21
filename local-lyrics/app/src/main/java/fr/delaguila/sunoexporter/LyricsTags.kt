package fr.delaguila.sunoexporter

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

object LyricsTags {
    private fun unicode(s:String) = s.replace("\u0000", "").toByteArray(Charsets.UTF_16)
    fun build(doc:LyricsDocument):ByteArray {
        val body = ByteArrayOutputStream()
        val frames = DataOutputStream(body)
        fun frame(id:String, data:ByteArray) {
            frames.writeBytes(id); frames.writeInt(data.size); frames.writeShort(0); frames.write(data)
        }
        listOf("TIT2" to "title", "TPE1" to "artist", "TALB" to "album", "TCON" to "tags", "TYER" to "created_at").forEach { (id,key) ->
            val value = doc.fields[key].orEmpty().let { if (id=="TYER") it.take(4).takeIf { y -> y.matches(Regex("[0-9]{4}")) }.orEmpty() else it }
            if (value.isNotBlank()) frame(id, byteArrayOf(1)+unicode(value))
        }
        val lang = doc.fields["lyrics_language"]?.lowercase()?.takeIf { it.matches(Regex("[a-z]{3}")) } ?: "und"
        val prefix = byteArrayOf(1)+lang.toByteArray(Charsets.US_ASCII)
        val end = byteArrayOf(0,0)
        val emptyDescription = unicode("\u200B").copyOf(2)+end // UTF-16 BOM + empty terminated descriptor
        val full = doc.lyrics.ifBlank { doc.cues.sortedBy { it.ms }.joinToString("\n") { it.text } }
        if (full.isNotBlank()) frame("USLT", prefix+emptyDescription+unicode(full))
        if (doc.cues.isNotEmpty()) {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { sync ->
                sync.write(prefix); sync.writeByte(2); sync.writeByte(1); sync.write(emptyDescription)
                doc.cues.sortedBy { it.ms }.forEach { sync.write(unicode(it.text)); sync.write(end); sync.writeInt(it.ms) }
            }
            frame("SYLT", bytes.toByteArray())
        }
        val size = body.size()
        return byteArrayOf(73,68,51,3,0,0) + ByteArray(4) { ((size shr (7*(3-it))) and 127).toByte() }+body.toByteArray()
    }
}
