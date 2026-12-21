package fr.delaguila.sunoexporter

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Minimal ID3v2.3 writer (TIT2, TPE1, TALB, TCON, TYER, TRCK, USLT, SYLT, APIC).
 * USLT/SYLT utilisent UTF-16 (BOM) pour que paroles accentuées et CJK survivent.
 */
object Id3 {
    private val LATIN1: Charset = Charset.forName("ISO-8859-1")
    private val UTF16LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())

    private fun synchsafe(n: Int): ByteArray = byteArrayOf(
        ((n shr 21) and 0x7F).toByte(),
        ((n shr 14) and 0x7F).toByte(),
        ((n shr 7) and 0x7F).toByte(),
        (n and 0x7F).toByte()
    )

    private fun textFrame(id: String, value: String): ByteArray? {
        if (value.isBlank()) return null
        val data = byteArrayOf(0) + value.toByteArray(LATIN1)
        return frame(id, data)
    }

    private fun utf16(s: String): ByteArray = UTF16LE_BOM + s.toByteArray(Charsets.UTF_16LE)

    private fun unicodeTextFrame(id: String, lang: String, value: String): ByteArray {
        val data = byteArrayOf(1) + lang.toByteArray(LATIN1) + UTF16LE_BOM + byteArrayOf(0, 0) + utf16(value)
        return frame(id, data)
    }

    /**
     * SYLT (paroles synchronisées, millisecondes) : layout vérifié par relecture
     * mutagen — encoding, langue, format(2=ms), type(1=paroles), description
     * UTF-16 vide, puis paires (texte UTF-16 terminé 00 00, timestamp 4 octets BE).
     */
    private fun syltFrame(lang: String, cues: List<LyricsSync.Cue>): ByteArray {
        val data = ByteArrayOutputStream()
        data.write(byteArrayOf(1) + lang.toByteArray(LATIN1) + byteArrayOf(2, 1) + UTF16LE_BOM + byteArrayOf(0, 0))
        for (cue in cues.sortedBy { it.ms }) {
            data.write(utf16(cue.text.replace("\u0000", "")))
            data.write(byteArrayOf(0, 0))
            data.write(byteArrayOf(
                ((cue.ms shr 24) and 0xFF).toByte(), ((cue.ms shr 16) and 0xFF).toByte(),
                ((cue.ms shr 8) and 0xFF).toByte(), (cue.ms and 0xFF).toByte()
            ))
        }
        return frame("SYLT", data.toByteArray())
    }

    private fun frame(id: String, data: ByteArray): ByteArray {
        val header = ByteArrayOutputStream(10)
        header.write(id.toByteArray(LATIN1))
        header.write(byteArrayOf(
            ((data.size shr 24) and 0xFF).toByte(),
            ((data.size shr 16) and 0xFF).toByte(),
            ((data.size shr 8) and 0xFF).toByte(),
            (data.size and 0xFF).toByte(),
            0, 0
        ))
        header.write(data)
        return header.toByteArray()
    }

    fun build(
        title: String, artist: String, album: String, genre: String,
        year: String, track: String, lyrics: String,
        coverBytes: ByteArray?, coverMime: String,
        cues: List<LyricsSync.Cue> = emptyList()
    ): ByteArray {
        val body = ByteArrayOutputStream()
        listOf(
            textFrame("TIT2", title),
            textFrame("TPE1", artist),
            textFrame("TALB", album),
            textFrame("TCON", genre),
            textFrame("TYER", year),
            textFrame("TRCK", track)
        ).forEach { it?.let { f -> body.write(f) } }

        if (lyrics.isNotBlank()) {
            body.write(unicodeTextFrame("USLT", "eng", lyrics))
        }
        if (cues.isNotEmpty()) {
            body.write(syltFrame("eng", cues))
        }

        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val data = ByteArrayOutputStream()
            data.write(0) // ISO-8859-1 encoding byte
            data.write(coverMime.toByteArray(LATIN1))
            data.write(0) // terminateur du MIME
            data.write(3) // type d'image : 3 = pochette frontale
            data.write(0) // description vide, terminée par 0x00
            data.write(coverBytes)
            body.write(frame("APIC", data.toByteArray()))
        }

        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream(10 + bodyBytes.size)
        out.write("ID3".toByteArray(LATIN1))
        out.write(byteArrayOf(3, 0, 0))
        out.write(synchsafe(bodyBytes.size))
        out.write(bodyBytes)
        return out.toByteArray()
    }
}
