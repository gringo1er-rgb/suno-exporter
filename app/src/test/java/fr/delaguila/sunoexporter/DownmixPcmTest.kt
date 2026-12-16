package fr.delaguila.sunoexporter

import android.media.AudioFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class DownmixPcmTest {

    private fun le32(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
    )

    @Test fun int32TakesUpperHalf() {
        // Échantillons 32 bits dont la valeur 16 bits est dans les bits hauts :
        // c'est le format rendu par les décodeurs 32 bits d'Android.
        val raw = le32(0x1234_0000) + le32((-0x5678).toInt() shl 16) + le32(0x7FFF_0000.toInt())
        val pcm = ByteArray(6)
        val w = Mp3Converter.downmixPcm(raw, raw.size, AudioFormat.ENCODING_PCM_32BIT, pcm)
        assertEquals(6, w)
        assertArrayEquals(byteArrayOf(0x34, 0x12, 0x88.toByte(), 0xA9.toByte(), 0xFF.toByte(), 0x7F), pcm)
    }

    @Test fun float32Scaled() {
        val f = floatArrayOf(1.0f, -1.0f, 0.5f)
        val raw = ByteArray(12)
        f.forEachIndexed { i, v ->
            val bits = java.lang.Float.floatToIntBits(v)
            for (b in 0..3) raw[i * 4 + b] = ((bits shr (8 * b)) and 0xFF).toByte()
        }
        val pcm = ByteArray(6)
        val w = Mp3Converter.downmixPcm(raw, raw.size, AudioFormat.ENCODING_PCM_FLOAT, pcm)
        assertEquals(6, w)
        val s0 = (pcm[0].toInt() and 0xFF) or ((pcm[1].toInt() and 0xFF) shl 8)
        val s2 = (pcm[4].toInt() and 0xFF) or ((pcm[5].toInt() and 0xFF) shl 8)
        assertEquals(32767, s0)
        assertEquals(16383, s2)
    }
}
