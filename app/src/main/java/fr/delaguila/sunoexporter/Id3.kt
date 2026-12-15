package fr.delaguila.sunoexporter

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Minimal ID3v2.3 writer (TIT2, TPE1, TALB, TCON, TYER, TRCK, USLT, APIC). */
object Id3 {
    private val LATIN1: Charset = Charset.forName("ISO-8859-1")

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
        coverBytes: ByteArray?, coverMime: String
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
            val data = byteArrayOf(0) + "eng".toByteArray(LATIN1) + byteArrayOf(0) +
                lyrics.toByteArray(LATIN1)
            body.write(frame("USLT", data))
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
