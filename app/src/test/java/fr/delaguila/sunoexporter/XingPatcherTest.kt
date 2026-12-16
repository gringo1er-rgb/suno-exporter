package fr.delaguila.sunoexporter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XingPatcherTest {

    private fun frame(): ByteArray = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x94.toByte(), 0x64) // 128k 48k joint

    private fun stream(nFrames: Int): ByteArray {
        val mp3 = ByteArray(384 * nFrames)
        var p = 0
        while (p + 4 <= mp3.size) { frame().copyInto(mp3, p); p += 384 }
        return mp3
    }

    private fun be(d: ByteArray, i: Int) =
        ((d[i].toLong() and 0xFF) shl 24) or ((d[i + 1].toLong() and 0xFF) shl 16) or
            ((d[i + 2].toLong() and 0xFF) shl 8) or (d[i + 3].toLong() and 0xFF)

    @Test fun patchesPlaceholderFrame() {
        val mp3 = stream(10)
        assertTrue(XingPatcher.patch(mp3, (10 + mp3.size).toLong()))
        assertEquals("Xing", String(mp3, 36, 4, Charsets.ISO_8859_1))
        assertEquals(0x07, be(mp3, 40))
        assertEquals(10, be(mp3, 44))                 // trames
        assertEquals((10 + mp3.size).toLong(), be(mp3, 48)) // octets totaux
        assertEquals(0, mp3[36 + 16].toInt())          // TOC[0]
        assertTrue(mp3[36 + 16 + 99].toInt() and 0xFF > 200) // TOC[99] proche de 256
    }

    @Test fun idempotent() {
        val mp3 = stream(10)
        assertTrue(XingPatcher.patch(mp3, 1L))
        val copy = mp3.copyOf()
        assertTrue(XingPatcher.patch(copy, 1L))
        // deuxième passe ne change rien (déjà "Xing")
        assertEquals(10, be(copy, 44))
    }

    @Test fun refusesNonPlaceholderFirstFrame() {
        val mp3 = stream(10)
        mp3[100] = 0x7F // trame réelle (non vide) : ne pas écraser
        assertFalse(XingPatcher.patch(mp3, 1L))
    }
}
